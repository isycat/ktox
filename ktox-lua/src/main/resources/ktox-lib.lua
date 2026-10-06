-- ktox-lib.lua
-- Runtime support library for Kotlin-to-Lua transpiled code.
-- Provides Lua equivalents of Kotlin standard-library scope functions and
-- iterable/collection functions.
--
-- Performance notes: all collection helpers use numeric-for loops
-- (faster than ipairs — no iterator closure), cache #t in a local when
-- used more than once, and build result tables with index assignment +
-- counter rather than table.insert (avoids the function-call overhead).

-- -------------------------------------------------------------------------
-- Module guard – prevent re-executing on repeated require() calls.
-- Lua's require() caches via package.loaded, but this guard also protects
-- against dofile() or manual re-loading in embedded environments.
-- -------------------------------------------------------------------------

if _G.ktox_lib_loaded then return end
_G.ktox_lib_loaded = true

-- -------------------------------------------------------------------------
-- The null element
-- -------------------------------------------------------------------------
-- A lua table cannot hold a nil. The slot is simply ABSENT: `#` stops at it, `pairs` never sees the
-- key, and the next `table.insert` takes its place. So every Kotlin collection whose elements can be
-- null lost them: `listOf("a", null, "b")` had ONE element, `mutableListOf<String?>()` stored nothing
-- for an added null, and a map entry with a null value was not in the map at all. Nothing threw.
--
-- A null element is a VALUE here: one unique table, shared by every collection. It goes INTO a slot
-- through ktox_box and comes OUT of one through ktox_unbox, so nothing outside a collection ever
-- holds it: transpiled code reads and writes a plain nil, exactly as the Kotlin writes `null`.
--
-- Its metatable answers for the shapes a leak would otherwise make unreadable: it PRINTS as "null",
-- which is what Kotlin prints, and every other use of it is the NullPointerException Kotlin throws
-- for the same use of a null.
local function _ktox_null_npe(what)
    return function()
        ktox_throw("NullPointerException", what)
    end
end

ktox_null =
    setmetatable({}, {
        __tostring = function()
            return "null"
        end,
        __index = _ktox_null_npe("a null value has no members"),
        __newindex = _ktox_null_npe("a null value has no members"),
        __concat = _ktox_null_npe("a null value is not a string"),
        __call = _ktox_null_npe("a null value is not a function"),
        __add = _ktox_null_npe("a null value is not a number"),
        __sub = _ktox_null_npe("a null value is not a number"),
        __mul = _ktox_null_npe("a null value is not a number"),
        __div = _ktox_null_npe("a null value is not a number"),
        __mod = _ktox_null_npe("a null value is not a number"),
        __pow = _ktox_null_npe("a null value is not a number"),
        __unm = _ktox_null_npe("a null value is not a number"),
        __lt = _ktox_null_npe("a null value does not compare"),
        __le = _ktox_null_npe("a null value does not compare"),
    })

local ktox_null = ktox_null

-- Kotlin's Unit object, where a program reads it as a value: a lua function answering Unit returns nothing, so core
-- marks the reads and each one answers this. It prints as Kotlin prints it, and is equal to itself alone.
ktox_Unit = setmetatable({}, { __tostring = function() return "kotlin.Unit" end })

-- What an expression of type Unit answers once evaluated (its argument, the expression, is evaluated by the call).
function ktox_unit()
    return ktox_Unit
end

--- The value that goes INTO a collection slot: a null becomes the sentinel, everything else is itself.
function ktox_box(v)
    if v == nil then
        return ktox_null
    end
    return v
end

--- A vararg's arguments as the array a function receives them in, a null held as the sentinel a collection holds it
--- as: `{...}` ends at the first nil, and select("#", ...) counts every argument, a trailing nil included.
function ktox_varargs(...)
    local n = select("#", ...)
    local t = { ... }
    for i = 1, n do
        if t[i] == nil then t[i] = ktox_null end
    end
    return t
end

--- The value that comes OUT of a collection slot: the sentinel becomes a null, everything else is itself.
function ktox_unbox(v)
    if v == ktox_null then
        return nil
    end
    return v
end

--- Whether a SLOT holds the given value. Both sides are boxed, so two nulls are the one sentinel and
--- compare equal by identity; a structural comparer is only asked about two values that are there.
function ktox_slotEq(slot, boxed, eq)
    if slot == boxed then
        return true
    end
    if slot == ktox_null or boxed == ktox_null then
        return false
    end
    return eq ~= nil and eq(slot, boxed)
end

local box, unbox, slotEq = ktox_box, ktox_unbox, ktox_slotEq

-- -------------------------------------------------------------------------
-- Require deduplication
-- -------------------------------------------------------------------------

-- ktox_require: deduplicated require. Calls require() at most once per path.
local _ktox_required = {}
-- -------------------------------------------------------------------------
-- Kotlin exception model
-- -------------------------------------------------------------------------
-- `throw IllegalStateException(msg)` lowers to error(ktox_exception(...)): a typed error VALUE
-- carrying the type name, its supertype chain, and the message. Catch clauses type-match via
-- ktox_exception_matches; catch parameters normalize via ktox_exception_wrap so `e.message`
-- works for plain-string lua errors too.

local _ktox_exception_mt = {
    __tostring = function(e)
        return (e.__ktox_exception or "Exception") .. ": " .. tostring(e.message)
    end,
}

function ktox_exception(typeName, message, supertypes, cause)
    return setmetatable(
        {__ktox_exception = typeName, __supertypes = supertypes or {}, message = message, cause = cause},
        _ktox_exception_mt
    )
end

-- The RuntimeException supertype chain every kotlin.collections stdlib throw carries.
local _KTOX_RUNTIME_SUPERTYPES = {RuntimeException = true, Exception = true, Throwable = true}

-- Raises a TYPED Kotlin runtime exception from a stdlib helper.
--
-- A plain `error("no such element")` raises a STRING, and ktox_exception_matches rejects a non-table
-- for every clause except Exception/Throwable — so `try { xs.first() } catch (e: NoSuchElementException)`
-- did NOT catch, and the error escaped past the handler the author wrote. Every helper below that
-- Kotlin documents as throwing raises through here instead.
--
-- Each type carries its own supertype chain: a NumberFormatException is an IllegalArgumentException too, so a clause
-- naming that takes a failed parse. Every chain other than the RuntimeException one is below, as core's
-- KotlinMetadata.EXCEPTION_SUPERTYPES keeps them (LuaRuntimeThrowChainTest holds the two to one another).
local _KTOX_THROWN_SUPERTYPES = {
    Throwable = {},
    Exception = {Throwable = true},
    Error = {Throwable = true},
    NotImplementedError = {Error = true, Throwable = true},
    RuntimeException = {Exception = true, Throwable = true},
    NumberFormatException = {IllegalArgumentException = true, RuntimeException = true, Exception = true, Throwable = true},
    ArrayIndexOutOfBoundsException = {IndexOutOfBoundsException = true, RuntimeException = true, Exception = true, Throwable = true},
    StringIndexOutOfBoundsException = {IndexOutOfBoundsException = true, RuntimeException = true, Exception = true, Throwable = true},
}

function ktox_throw(typeName, message)
    error(ktox_exception(typeName, message, _KTOX_THROWN_SUPERTYPES[typeName] or _KTOX_RUNTIME_SUPERTYPES), 2)
end

-- Kotlin's Result: what `runCatching { }` answers - the value, or the exception the block raised. A runtime class:
-- its members are its own (core's RUNTIME_CLASS_MEMBER), and the failure it holds is the typed exception table
-- ktox_throw raises; a raw lua error becomes a RuntimeException carrying its text.
local KtoxResult = {}
KtoxResult.__index = KtoxResult

local function ktox_result_success(v)
    return setmetatable({value = v, isSuccess = true, isFailure = false}, KtoxResult)
end

local function ktox_result_failure(e)
    return setmetatable({failure = e, isSuccess = false, isFailure = true}, KtoxResult)
end

function KtoxResult:getOrNull() return self.value end
function KtoxResult:exceptionOrNull() return self.failure end
function KtoxResult:getOrThrow()
    if self.isFailure then error(self.failure, 0) end
    return self.value
end
function KtoxResult:getOrDefault(d)
    if self.isFailure then return d end
    return self.value
end
function KtoxResult:getOrElse(fn)
    if self.isFailure then return fn(self.failure) end
    return self.value
end
function KtoxResult:map(fn)
    if self.isFailure then return self end
    return ktox_result_success(fn(self.value))
end
function KtoxResult:mapCatching(fn)
    if self.isFailure then return self end
    local value = self.value
    return ktox_runCatching(function() return fn(value) end)
end
function KtoxResult:onSuccess(fn)
    if self.isSuccess then fn(self.value) end
    return self
end
function KtoxResult:onFailure(fn)
    if self.isFailure then fn(self.failure) end
    return self
end
function KtoxResult:fold(onSuccess, onFailure)
    if self.isFailure then return onFailure(self.failure) end
    return onSuccess(self.value)
end
function KtoxResult:recover(fn)
    if self.isFailure then return ktox_result_success(fn(self.failure)) end
    return self
end
function KtoxResult:toString()
    if self.isFailure then return "Failure(" .. ktox_tostring(self.failure) .. ")" end
    return "Success(" .. ktox_tostring(self.value) .. ")"
end
KtoxResult.__tostring = function(r) return r:toString() end

function ktox_runCatching(fn)
    local ok, r = pcall(fn)
    if ok then return ktox_result_success(r) end
    if type(r) == "table" then
        -- A `return` out of the block (runCatching is inline in Kotlin) leaves through here: it is no failure, and it
        -- goes on to the function it returns from.
        if rawget(r, "__ktox_exit") ~= nil then error(r, 0) end
        -- A thrown exception of the standard library, or of the program's own classes, is held as itself.
        if rawget(r, "__ktox_exception") ~= nil or ktox_isinstance(r, Exception) then return ktox_result_failure(r) end
    end
    return ktox_result_failure(ktox_exception("RuntimeException", tostring(r), _KTOX_RUNTIME_SUPERTYPES))
end

-- A lateinit property's read: its value, or Kotlin's UninitializedPropertyAccessException (with Kotlin's message) for
-- a read before the property's first assignment - the field is nil until then.
function ktox_lateinit(value, name)
    if value == nil then ktox_throw("UninitializedPropertyAccessException", "lateinit property " .. name .. " has not been initialized") end
    return value
end

-- The Kotlin precondition family. `check`/`checkNotNull`/`requireNotNull` land here as the flat
-- globals the classified calls name (nothing in lua claims them); bare `require` COLLIDES with
-- lua's module loader -- a SATISFIED `require(x > 0)` aborted the caller with "string expected,
-- got boolean" -- so its calls are RENAMED to ktox_require_that at emission (KTOX-ISSUES #284:
-- `check` was a nil call from a green build). The message may be the lazy lambda Kotlin passes:
-- called only on failure.
local function ktox_precond_message(msg, default)
    if msg == nil then return default end
    if type(msg) == "function" then return tostring(msg()) end
    return tostring(msg)
end

function ktox_require_that(cond, msg)
    if not cond then ktox_throw("IllegalArgumentException", ktox_precond_message(msg, "Failed requirement.")) end
end

function check(cond, msg)
    if not cond then ktox_throw("IllegalStateException", ktox_precond_message(msg, "Check failed.")) end
end

function requireNotNull(value, msg)
    if value == nil then ktox_throw("IllegalArgumentException", ktox_precond_message(msg, "Required value was null.")) end
    return value
end

function checkNotNull(value, msg)
    if value == nil then ktox_throw("IllegalStateException", ktox_precond_message(msg, "Required value was null.")) end
    return value
end

-- Whether a caught error matches a Kotlin catch clause's declared type. Throwable takes everything.
-- A ktox exception VALUE matches its own type or a recorded supertype, and nothing else: an Error
-- (what TODO() throws) is no Exception. Any other lua error is a runtime failure, which Exception
-- takes too; a transpiled user exception CLASS instance matches via the metatable chain.
function ktox_exception_matches(err, typeName)
    -- A non-local exit passing through (a jump leaving an inlined lambda) is no clause's exception.
    if type(err) == "table" and err.__ktox_exit ~= nil then return false end
    if typeName == "Throwable" then return true end
    if type(err) == "table" and err.__ktox_exception ~= nil then
        return err.__ktox_exception == typeName or err.__supertypes[typeName] == true
    end
    if typeName == "Exception" then return true end
    if type(err) ~= "table" then return false end
    local cls = _G[typeName]
    if cls ~= nil then return ktox_isinstance(err, cls) end
    return false
end

-- `v is <a standard library exception>` (core's STDLIB_EXCEPTION_CHECK). A thrown one answers from its name and its
-- supertype chain, as a catch clause does; a program's own exception class from its class, built on the root below.
-- Unlike a catch clause, which is handed only what was thrown, a check is handed any value: a string, a table of any
-- other kind or nil is no exception at all, Exception and Throwable included. The fields are read raw, so a value
-- whose metatable answers every key (or throws for one) answers for itself alone.
function ktox_isException(v, typeName)
    if type(v) ~= "table" or rawget(v, "__ktox_exit") ~= nil then return false end
    local name = rawget(v, "__ktox_exception")
    if name ~= nil then
        return typeName == "Throwable" or name == typeName or rawget(v, "__supertypes")[typeName] == true
    end
    local cls = rawget(_G, typeName)
    return cls ~= nil and ktox_isinstance(v, cls)
end

-- Normalizes a caught error for the catch parameter: table errors pass through; plain-string
-- lua errors gain a .message (and tostring) so Kotlin `e.message` reads work.
function ktox_exception_wrap(err)
    if type(err) == "table" then return err end
    return ktox_exception("Exception", tostring(err), {Throwable = true})
end

-- Base classes for TRANSPILED user exception types. `throw IllegalStateException(msg)` lowers
-- to a ktox_exception VALUE (above), but a user `class FooError(msg) : Exception(msg)` transpiles
-- as a REGULAR class whose emitted `setmetatable({}, {__index = Exception})` and `Exception:new()`
-- need these stdlib bases to exist as globals — without them the subclass ctor indexes a nil
-- `Exception` at load (pocket2 shared/Errors.lua). Throwable/RuntimeException alias the same root
-- so any of the common Kotlin bases resolves; subclasses override :new/:toString as usual.
Exception = {}
Exception.__index = Exception
function Exception:new(message, cause)
    -- Kotlin's (message, cause): `e.cause?.message` reads the cause an exception was built with.
    return setmetatable({message = message, cause = cause}, self)
end
function Exception:toString()
    return (self.__ktox_exception or "Exception") .. ": " .. tostring(self.message)
end
Exception.__tostring = function(e) return e:toString() end

Throwable = Exception
RuntimeException = Exception

-- Which arrays are SETS. A set is the array a list is, its elements kept distinct in insertion order, so the value
-- alone cannot say which of the two it is: every function that answers a set marks the table it answers. Weak-keyed,
-- so a dropped set leaves nothing behind; the array carries nothing, and crosses the wire as it always did. An array
-- that comes back OVER the wire is not marked: what is typed as a set is still read as one, and an `is Set` on a
-- value typed Any answers for the arrays this VM made.
local _ktox_sets = setmetatable({}, {__mode = "k"})

function ktox_markSet(t)
    -- A set that may be null is marked where there is one.
    if t ~= nil then _ktox_sets[t] = true end
    return t
end

-- Which sets and maps are SORTED (Kotlin's TreeSet and TreeMap), and by what: the comparer `sortedSetOf`,
-- `toSortedSet`, `sortedMapOf` and `toSortedMap` were given, or ktox_compareValues. An add or a put on one inserts
-- at the position the comparer gives, so the order holds for the set's whole life, not only at its making.
_ktox_sorted = setmetatable({}, {__mode = "k"})

-- The 1-based position in the sorted array `keys` (its `n` elements, boxed) at which `k` (boxed) goes - after every
-- element that compares below it - and whether the element there compares EQUAL to it, which for a sorted set is
-- membership: Kotlin's TreeSet holds one of what its comparer cannot tell apart, `sortedSetOf(compareBy { it.length },
-- "a", "b")` has one element, and asked for "z" says yes.
local function ktox_sortedPosition(keys, n, k, cmp)
    local lo, hi = 1, n + 1
    local v = unbox(k)
    while lo < hi do
        local mid = math.floor((lo + hi) / 2)
        if cmp(unbox(keys[mid]), v) < 0 then lo = mid + 1 else hi = mid end
    end
    return lo, lo <= n and cmp(unbox(keys[lo]), v) == 0
end

-- Kotlin `as?` safe-cast guards (KTOX-ISSUES #10). ktox_as_type checks the lua primitive
-- type; ktox_as_instance checks class identity via ktox_isinstance. Both yield nil on
-- mismatch, matching Kotlin's safe-cast semantics.
-- `v is Char`: a Char is a one-character string here - one character of UTF-8, whatever its bytes (a String of one
-- character held as an Any is one too; documented).
function ktox_isChar(v)
    return type(v) == "string" and v:find("^[%z\1-\127\194-\244][\128-\191]*$") ~= nil
end

-- A value's runtime KIND test: a lua type name, "int" (a whole number - an Int, a Long; a Double is a number too),
-- or a container kind ("list", "map", "set" - a set is an array that a set's function answered, ktox_markSet -,
-- "pair", "triple", and "collection" for a list or a set).
function ktox_isKind(v, kind)
    if kind == "int" then return type(v) == "number" and v == math.floor(v) end
    if kind == "list" then return ktox_isListValue(v) and not _ktox_sets[v] end
    if kind == "set" then return _ktox_sets[v] == true end
    if kind == "collection" then return ktox_isListValue(v) end
    if kind == "map" then return ktox_isMapValue(v) end
    if kind == "pair" then return ktox_isPairValue(v) end
    if kind == "triple" then return ktox_isTripleValue(v) end
    return type(v) == kind
end

function ktox_as_type(v, t)
    if ktox_isKind(v, t) then return v end
    return nil
end

-- `v as? T` against a reified T: the value when it is one (ktox_isinstance_of's descriptor), else nil.
function ktox_as_reified(v, cls)
    if v ~= nil and ktox_isinstance_of(v, cls) then return v end
    return nil
end

function ktox_as_instance(v, cls, ...)
    if cls ~= nil and ktox_isinstance(v, cls, ...) then return v end
    return nil
end

-- An enum's ENTRY is a bare value (the string or the number that crosses the wire), so it has no member on it. For
-- each entry, the enum declares what answers the members a supertype reaches (`interface Labelled { fun label() }`
-- with `enum class Suit : Labelled`): a table of those members, each calling the enum's own function with the entry.
-- `members` names each function; it is called with the entry first, where a method call passes the table it is on.
function ktox_enum_selves(entries, members)
    local selves = {}
    for i = 1, #entries do
        local entry = entries[i]
        local self = {}
        for name, member in pairs(members) do
            self[name] = function(_, ...) return member(entry, ...) end
        end
        selves[entry] = self
    end
    return selves
end

-- What answers a member call for `value`, which is typed as an interface the enums after it implement: an instance
-- of a class is a table and answers for itself; an entry is answered by its enum (ktox_enum_selves).
function ktox_enum_self(value, ...)
    local kind = type(value)
    if kind == "table" or kind == "nil" or kind == "userdata" then return value end
    for i = 1, select("#", ...) do
        local selves = rawget((select(i, ...)), "__ktox_self")
        local self = selves and selves[value]
        if self ~= nil then return self end
    end
    return value
end

-- A plain `as` to a built-in kind: the value when it is of the kind, Kotlin's ClassCastException when it is not, and
-- its NullPointerException for a nil into a non-null type. `as?` answers nil instead (ktox_as_type).
function ktox_cast(v, t, nullable)
    if v == nil then
        if nullable then return nil end
        ktox_throw("NullPointerException", "null cannot be cast to non-null type " .. t)
    end
    if ktox_isKind(v, t) then return v end
    ktox_throw("ClassCastException", type(v) .. " cannot be cast to " .. t)
end

-- Tracks module load state: "loading" while the module body runs, true when done. A require
-- RE-ENTERING a module that is still loading is a CYCLE. Valid Kotlin allows mutually-
-- referencing files (on the JVM a partially-initialized class IS observable during circular
-- static init, not an error), and emissions resolve cross-file symbols through GLOBALS at
-- call time — so the second entry safely CONTINUES with the module half-loaded, CommonJS-
-- style. The residual hazard is an INCLUDE-TIME read of a half-loaded module (extending its
-- class, iterating its config val): a re-entry used to silently return nil and make those
-- invisible (KTOX-ISSUES #30), then hard-errored on every cycle, which also rejected the
-- harmless call-time-resolved majority (KTOX-ISSUES #53). Now the diagnostic prints the
-- chain once per cycle edge so include-time hazards stay findable without rejecting valid
-- Kotlin.
local _ktox_require_stack = {}
local _ktox_cycle_warned = {}
local _ktox_cycle_names = {}

-- ktox_current_module: the module path currently being loaded by ktox_require, or nil outside
-- one. This is the only way to learn a chunk's own path in a VM with no debug library (Dota's
-- CLIENT vscript VM), where `debug.getinfo(n, "S").source` is unavailable.
function ktox_current_module()
    return _ktox_require_stack[#_ktox_require_stack]
end

-- The public NAMES of vals core initializes on first read (a companion's, an object's or a top-level val that reads
-- another declaration): each is set to its value once loading settles - when the root ktox_require finishes, every
-- module there - for a reader outside the program (hand-written lua, the engine) that reads the name, not the getter.
local _ktox_settle_faces = {}

function ktox_face_at_settle(fn)
    _ktox_settle_faces[#_ktox_settle_faces + 1] = fn
end

function ktox_settle_faces()
    while #_ktox_settle_faces > 0 do
        local pending = _ktox_settle_faces
        _ktox_settle_faces = {}
        for i = 1, #pending do pending[i]() end
    end
end

function ktox_require(path)
    local state = _ktox_required[path]
    if state == true then return end
    if state == "loading" then
        -- Valid Kotlin: symbols resolve through globals at call time, so continuing
        -- half-loaded is safe (see the note above). Cycle edges are COLLECTED and printed
        -- as ONE summary line when the root require finishes -- a line per module was a
        -- wall of boot noise in every VM.
        if not _ktox_cycle_warned[path] then
            _ktox_cycle_warned[path] = true
            table.insert(_ktox_cycle_names, path)
        end
        return
    end
    _ktox_required[path] = "loading"
    table.insert(_ktox_require_stack, path)
    local ok, err = pcall(require, path)
    table.remove(_ktox_require_stack)
    if not ok then
        _ktox_required[path] = nil
        error(err, 0)
    end
    _ktox_required[path] = true
    if #_ktox_require_stack == 0 then
        -- Base links frozen nil by a cycle above are repairable now (see ktox_defer_base).
        local unresolved = ktox_heal_deferred_bases()
        if unresolved ~= nil and #unresolved > 0 then
            local names = {}
            for i = 1, #unresolved do
                names[i] = tostring(rawget(unresolved[i], "__ktox_class_name") or "?")
                    .. " : " .. tostring(rawget(unresolved[i], "__ktox_base_name"))
            end
            print("[ktox] " .. #unresolved .. " class(es) have NO base class -- inherited members "
                .. "are missing: " .. table.concat(names, ", "))
        end
    end
    if #_ktox_require_stack == 0 then ktox_settle_faces() end
    if #_ktox_require_stack == 0 and #_ktox_cycle_names > 0 then
        print("[ktox] " .. #_ktox_cycle_names .. " circular require(s), continuing half-loaded: "
            .. table.concat(_ktox_cycle_names, ", "))
        _ktox_cycle_names = {}
    end
end

-- -------------------------------------------------------------------------
-- Source-map traceback
-- -------------------------------------------------------------------------

-- ktox_sourcemap_traceback: register a Lua→Kotlin source map for fileName
-- and install a debug.traceback wrapper that rewrites ".lua:N" references
-- in tracebacks to "<kotlinFile>:M" using the registered maps.
--
-- fileName:    the Lua file name (from debug.getinfo(1).short_src).
-- kotlinFile:  the full Kotlin source file path (e.g. "features/Foo.kt").
-- sourceMap:   range-keyed table {["N"]=K, ["N-M"]=K, ...} where N/M are Lua
--              line numbers and K is the corresponding Kotlin line number.
-- Called once per module, at module load time.
-- Message-only stand-in for debug.traceback, for VMs that ship no debug library (Dota's CLIENT
-- vscript VM is one). It cannot produce a stack, but it MUST honour the real signature: an error
-- handler that calls debug.traceback and gets nil back raises "error in error handling", which
-- replaces the actual error message with nothing at all.
local function ktox_fallbackTraceback(...)
    local message = ...
    -- The real signature takes an optional leading coroutine.
    if type(message) == "thread" then message = select(2, ...) end
    local noStack = "stack traceback:\n\t[unavailable: this VM has no debug library]"
    if message == nil then return noStack end
    -- Non-string, non-number messages are returned untouched, as the real one does.
    if type(message) ~= "string" and type(message) ~= "number" then return message end
    return tostring(message) .. "\n" .. noStack
end

-- The message a traceback is built from: a value with a __tostring (a Kotlin exception) as its string form, anything
-- else as it is.
function ktox_traceback_message(message)
    if type(message) == "table" then
        local mt = getmetatable(message)
        if mt ~= nil and mt.__tostring ~= nil then return tostring(message) end
    end
    return message
end

-- Chunk names reach us in several shapes: a full `@D:/.../scripts/vscripts/pocket/Board.lua`
-- from debug.getinfo, a bare `Board.lua`, or a ktox_require module path. Normalising both the
-- registration key and the lookup to one form ("pocket/Board.lua") is what lets a traceback in
-- ANY of those shapes still resolve to its Kotlin file.
function ktox_normalise_chunk(name)
    if name == nil then return "" end
    local s = tostring(name)
    s = s:gsub("^@", "")
    s = s:gsub("\\", "/")
    -- No leading slash required: the chunk name may already be relative ("scripts/vscripts/x.lua").
    s = s:gsub(".*scripts/vscripts/", "")
    return s
end

function ktox_sourcemap_traceback(fileName, kotlinFile, sourceMap, kotlinPkg)
    -- A VM with no debug library cannot name its own chunk, so `fileName` arrives EMPTY and
    -- every module would overwrite one blank key, losing the whole registry. ktox_require knows
    -- the path there, so production keeps full file→Kotlin mapping for error messages.
    local key = ktox_normalise_chunk(fileName)
    if key == "" then
        local current = ktox_current_module()
        if current then key = current .. ".lua" end
    end
    _G.ktox_sourcemap = _G.ktox_sourcemap or {}
    _G.ktox_sourcemap[key] = {ktFile = kotlinFile, map = sourceMap, ktPkg = kotlinPkg}
    if _G.ktox_originalTraceback == nil then
        if debug ~= nil and debug.traceback then
            -- The normal path (server VM, tools mode): wrap the REAL traceback, so stacks keep
            -- their frames and every frame gets Kotlin line mapping. Untouched by the below.
            _G.ktox_originalTraceback = debug.traceback
        else
            -- Dota's CLIENT vscript VM in PRODUCTION ships no debug library. Installing a
            -- message-only fallback (rather than bailing out) keeps the host's error handler
            -- working, so a real error still reports its MESSAGE — which carries `file.lua:line`
            -- and so still gets Kotlin-mapped by the wrapper below. Only the STACK is lost.
            if debug == nil then
                -- Creating the table is a trade: code testing `if debug then debug.sethook(…)`
                -- would now reach a nil call. Nothing in ktox does that (every site tests the
                -- FUNCTION), and without it the host's handler fails and the error is replaced
                -- by "error in error handling" — no message at all.
                print("ktox: this VM has no debug library - installing a message-only traceback"
                    .. " (error messages keep Kotlin line mapping; stacks are unavailable).")
                _G.debug = {}
            else
                print("ktox: this VM has no debug.traceback - installing a message-only fallback"
                    .. " (error messages keep Kotlin line mapping; stacks are unavailable).")
            end
            debug.traceback = ktox_fallbackTraceback
            _G.ktox_originalTraceback = ktox_fallbackTraceback
        end
        debug.traceback = function(...)
            -- A Kotlin exception is a TABLE (ktox_exception), and Lua 5.1's traceback hands a message that is no
            -- string back untouched: a host reporting an uncaught error through this function got neither the
            -- message nor the stack. The exception's __tostring is its Kotlin form (`IllegalStateException: boom`).
            local first = ...
            local tb
            if type(first) == "thread" then
                local _, message, level = ...
                tb = _G.ktox_originalTraceback(first, ktox_traceback_message(message), level)
            else
                local message, level = ...
                tb = _G.ktox_originalTraceback(ktox_traceback_message(message), level)
            end
            if type(tb) ~= "string" then return tb end

            -- Rewrite error message: @FileName.lua:Line ... -> @ktox.lua(FileName.lua:Line) ...
            -- The goal is to keep @FileName.lua at the start so that the IDE can link to it.
            tb = tb:gsub("^(@%S+%.lua):(%d+)", function(fileAt, line)
                local fileNameWithAt = tostring(fileAt)
                local file = fileNameWithAt:sub(2)
                return "@ktox.lua(" .. file .. ":" .. line .. ")"
            end)

            -- Rewrite stack trace lines: FileName.lua:Line: in ... -> pkg(FileName.kt:Line): in ...
            return (tb:gsub("(%S+)%.lua:(%d+)", function(file, line)
                -- Normalised the same way as the registration key, so a chunk named by an
                -- absolute path still finds the entry a module path registered (and vice versa).
                local entry = _G.ktox_sourcemap[ktox_normalise_chunk(tostring(file) .. ".lua")]
                if entry then
                    local n = tonumber(line)
                    for key, val in pairs(entry.map) do
                        local rangeStart, rangeEnd = key:match("^(%d+)-(%d+)$")
                        if rangeStart then
                            if n >= tonumber(rangeStart) and n <= tonumber(rangeEnd) then
                                local ktFileName = entry.ktFile:match("([^/%\\]+)$") or entry.ktFile
                                local prefix = entry.ktPkg or ktFileName
                                if entry.ktPkg and entry.ktPkg ~= "" then
                                    return prefix .. "(" .. ktFileName .. ":" .. tostring(val) .. ")"
                                else
                                    return ktFileName .. ":" .. tostring(val)
                                end
                            end
                        else
                            if tonumber(key) == n then
                                local ktFileName = entry.ktFile:match("([^/%\\]+)$") or entry.ktFile
                                local prefix = entry.ktPkg or ktFileName
                                if entry.ktPkg and entry.ktPkg ~= "" then
                                    return prefix .. "(" .. ktFileName .. ":" .. tostring(val) .. ")"
                                else
                                    return ktFileName .. ":" .. tostring(val)
                                end
                            end
                        end
                    end
                end
                return file .. ".lua:" .. line
            end))
        end
    end
end


-- -------------------------------------------------------------------------
-- Standard functions
-- -------------------------------------------------------------------------

local original_print = print

-- println: standard print with newline.
function println(...)
    original_print(...)
end

if io and io.write then
    -- print without newline
    function print(...)
        local args = {...}
        for i, v in ipairs(args) do
            io.write(tostring(v))
            if i < #args then
                io.write("\t")
            end
        end
    end
else
    -- fallback: use original print (always newline, sorry)
    function print(...)
        original_print(...)
    end
end

-- Kotlin `also`: calls fn(obj), then returns obj.
-- Kotlin `String[i]` (0-based): one char = one-char string. Single evaluation of i.
function ktox_charAt(s, i)
    return string.sub(s, i + 1, i + 1)
end

function ktox_also(obj, fn)
    fn(obj)
    return obj
end

-- Kotlin `let`: calls fn(obj), returns fn's result.
function ktox_let(obj, fn)
    return fn(obj)
end

-- Kotlin `takeIf`: returns obj when fn(obj) is truthy, otherwise nil.
function ktox_takeIf(obj, fn)
    if fn(obj) then return obj end
    return nil
end

-- Kotlin `takeUnless`: returns obj when fn(obj) is falsy, otherwise nil.
function ktox_takeUnless(obj, fn)
    if fn(obj) then return nil end
    return obj
end

-- Kotlin `apply`: calls fn(obj) with obj as the receiver (`self`), then returns obj.
function ktox_apply(obj, fn)
    fn(obj)
    return obj
end

-- Null-safe call for statement use: calls fn(obj) only when obj is not nil.
-- Used by Kotlin `?.let`, `?.also`, `?.run`, `?.apply`, `?.takeIf` etc. when
-- the result is discarded, ensuring the receiver is evaluated exactly once.
function ktox_safe_call(obj, fn)
    if obj ~= nil then fn(obj) end
end

-- Null-safe call for EXPRESSION use: returns fn() when obj is not nil, else nil.
-- Unlike the `obj ~= nil and call or nil` idiom this preserves a `false` result.
function ktox_safe_result(obj, fn)
    if obj ~= nil then return fn() end
    return nil
end

-- Kotlin elvis `?:` operator: returns `a` when a ~= nil, otherwise `b`.
-- This avoids the `a and a or b` pitfall where `false` is treated as nil.
-- notNull: Kotlin's `!!` — throw on nil, hand back everything else. The lowering used to
-- drop the assertion entirely, which turned a guaranteed Kotlin NPE into nil flowing on
-- into arithmetic and concats far from the cause (#226).
-- Kotlin's `!!`: a null is a NullPointerException, which `catch (e: NullPointerException)` takes (a plain string error
-- only reached Exception and Throwable clauses).
function ktox_notNull(v)
    if v == nil then ktox_throw("NullPointerException", "non-null assertion failed") end
    return v
end

function ktox_elvis(a, b)
    if a ~= nil then return a else return b end
end

-- Kotlin elvis `?:` with a SIDE-EFFECTING right-hand side: Kotlin evaluates the RHS only
-- when the LHS is null, so an RHS containing any call arrives as a thunk (a plain
-- ktox_elvis argument would run it eagerly — `x ?: error("missing")` threw always).
function ktox_elvis_lazy(a, fallback)
    if a ~= nil then return a else return fallback() end
end

-- The metatable for a class that EXTENDS another. Under tolerated require cycles (see
-- ktox_require) the subclass declaration can run while the base module is HALF-LOADED — the
-- base global still nil — and a plain {__index = base} would freeze that nil in forever:
-- every inherited member then resolves to nil silently (pocket2 #259: side conditions lost
-- FieldEffect's defaults and the field tick crashed on a nil method). When the base is not
-- there yet, __index resolves it BY NAME on the first inherited lookup — the root require
-- has finished by any call time — and rewires itself to the plain table, so the steady
-- state pays nothing. A base that is STILL nil then is a genuine missing class: fail loud.
function ktox_extends(base, baseName)
    if base ~= nil then
        return {__index = base, __ktox_base_name = baseName}
    end
    local mt = {__ktox_base_name = baseName}
    mt.__index = function(_, k)
        local resolved = _G[baseName]
        if resolved == nil then
            error("ktox: base class '" .. baseName .. "' is not loaded (unresolved require cycle)", 2)
        end
        mt.__index = resolved
        return resolved[k]
    end
    return mt
end

-- Host-`class()` subclasses (Valve's class.lua and the engine's own) record their parent in the
-- class table's `__base__` slot, and every inherited member reaches its parent through it. The
-- link is frozen at DECLARATION, so a subclass declared while its base module is cycle-half-
-- loaded (the base global still nil) keeps `__base__ = nil` forever: the class inherits NOTHING,
-- silently, in every VM (pocket2: 652 of 671 move/passive classes, every family rule inert).
-- ktox_extends solves the same problem for plain ktox classes by resolving the base BY NAME on
-- first use; host classes cannot, because the metatable that would carry the resolver is SHARED
-- across every class the host makes. So the name is recorded on the CLASS, and the link is
-- repaired once loading settles -- by which time the base global is there.
local _ktox_deferred_bases = {}

-- Records `cls`'s declared base NAME and, when the link came out nil, queues it for repair.
function ktox_defer_base(cls, baseName)
    if type(cls) ~= "table" or baseName == nil then return end
    rawset(cls, "__ktox_base_name", baseName)
    if rawget(cls, "__base__") == nil then
        _ktox_deferred_bases[#_ktox_deferred_bases + 1] = cls
    end
end

-- Repairs every queued base link that now resolves. Classes whose base is STILL missing stay
-- queued: a later require may yet define it, and the require root reports whatever is left.
function ktox_heal_deferred_bases()
    local pending = _ktox_deferred_bases
    if #pending == 0 then return end
    local unresolved, n = {}, 0
    local healed, h = {}, 0
    for i = 1, #pending do
        local cls = pending[i]
        if rawget(cls, "__base__") == nil then
            local resolved = _G[rawget(cls, "__ktox_base_name")]
            if type(resolved) == "table" then
                rawset(cls, "__base__", resolved)
                h = h + 1
                healed[h] = cls
            else
                n = n + 1
                unresolved[n] = cls
            end
        end
    end
    _ktox_deferred_bases = unresolved
    -- A repaired link may not be the whole repair: a host runtime that dispatches through a
    -- SHARED class metatable reaches inherited members by copying them down instead, and that
    -- copy ran before the link existed. The host says what a repair means; this only says when.
    if h > 0 and _ktox_bases_healed ~= nil then _ktox_bases_healed(healed) end
    return unresolved
end

-- Kotlin `is` check for user-defined class types.
-- Walks the metatable chain of `obj` to determine if it is an instance of `cls`
-- or any of its parent classes (i.e. supports inheritance).
-- Returns true if `obj` was constructed from `cls` or a subclass of `cls`.
-- For primitive types (string, number, boolean) use Lua's type() directly.
--
-- Class metatable chain (as emitted by ktox-lua):
--   instance         → getmetatable → DogClass
--   DogClass         = setmetatable({}, {__index = AnimalClass})
--                       getmetatable → {__index = AnimalClass}
--   AnimalClass      = setmetatable({}, …) or plain {}
--                       getmetatable → {__index = …} or nil (no further parent)
-- What a host-made instance says of its class through the host's own dispatch: the interfaces its class
-- lists and its class name. One named function, so the pcall that guards the read allocates nothing.
local function ktox_host_class_info(obj)
    return obj.__ktox_interfaces, obj.__ktox_class_name
end

-- The last-resort answers of ktox_isinstance, by the host metatable asked and then by the class asked for.
-- Weak-keyed: a metatable the host drops takes its answers with it.
_ktox_host_answers = setmetatable({}, {__mode = "k"})

-- Whether v is a value of the standard library interface `fqn` names (core's STANDARD_INTERFACE_CHECK): a value the
-- runtime holds in a shape of its own - a string is a CharSequence and a Comparable, a list or a set an Iterable - or
-- an instance whose class records the interface by that name, the runtime library's sequences and iterators among them.
local _ktox_standardProbes = {}
function ktox_isStandard(v, fqn)
    if v == nil or v == ktox_null then return false end
    local t = type(v)
    if fqn == "kotlin.CharSequence" then
        if t == "string" or getmetatable(v) == ktox_StringBuilder_mt then return true end
    elseif fqn == "kotlin.Comparable" then
        if t == "string" or t == "number" or t == "boolean" then return true end
    elseif fqn == "kotlin.collections.Iterable" or fqn == "kotlin.collections.MutableIterable" then
        if ktox_isKind(v, "collection") then return true end
    end
    if t ~= "table" then return false end
    local probe = _ktox_standardProbes[fqn]
    if probe == nil then
        probe = { __ktox_class_name = fqn }
        _ktox_standardProbes[fqn] = probe
    end
    return ktox_isinstance(v, probe)
end

function ktox_isinstance(obj, cls, ...)
    if obj == nil or cls == nil then return false end
    -- An ENUM's entry is a bare value: it is one of the enum's when the enum names it. And a value of an interface
    -- may be an entry of an enum that implements it, which the check lists after the interface.
    if type(obj) ~= "table" then
        local names = rawget(cls, "__ktox_name")
        if names ~= nil then return names[obj] ~= nil end
        for i = 1, select("#", ...) do
            local entries = rawget((select(i, ...)), "__ktox_name")
            if entries ~= nil and entries[obj] ~= nil then return true end
        end
    end
    -- An OBJECT declaration is the instance and the declaration at once, so the interfaces it
    -- satisfies are recorded on the singleton itself; the class chain above it never carries them,
    -- and an interface-only object has no metatable to walk at all.
    local want = rawget(cls, "__ktox_class_name")
    if want ~= nil and type(obj) == "table" then
        local own = rawget(obj, "__ktox_interfaces")
        if own ~= nil then
            for i = 1, #own do
                if own[i] == want then return true end
            end
        end
    end
    local mt = getmetatable(obj)
    if mt == nil then return false end
    -- Two instance shapes exist:
    --  * ktox instances: the metatable IS the class table (Class.__index = Class).
    --  * host-`class()` / engine-created instances (dota modifiers, abilities): the
    --    metatable is an ANONYMOUS {__index = Class} wrapper — comparing it against the
    --    class never matched, so EVERY runtime is-check on an engine-made instance was
    --    silently false (pocket2 #88: battle listeners never registered, battledata
    --    lookups always nil).
    local c = mt
    if c ~= cls and type(c) == "table" then
        local target = rawget(c, "__index")
        if type(target) == "table" and target ~= c then c = target end
    end
    -- INTERFACES have no runtime link: a class table's single base chain cannot reach them, so a
    -- marker-interface check was unconditionally false (pocket2 #175: Mold Breaker and
    -- Neutralizing Gas never suppressed anything). Implementors record the interfaces they
    -- satisfy BY NAME in __ktox_interfaces; the interface table carries its own name.
    local wantInterface = want
    local seen = {}
    while type(c) == "table" and not seen[c] do
        if c == cls then return true end
        seen[c] = true
        if wantInterface ~= nil then
            local ifaces = rawget(c, "__ktox_interfaces")
            if ifaces ~= nil then
                for i = 1, #ifaces do
                    if ifaces[i] == wantInterface then return true end
                end
            end
        end
        -- Parent link: host classes store __base__; ktox classes chain through the class
        -- table's metatable {__index = ParentClass} proxy (which ktox also sets on host
        -- classes for source subclassing). A ktox_extends link that has not healed yet is a
        -- FUNCTION — resolve the recorded base name the same way it would, and heal it here.
        local nxt = rawget(c, "__base__")
        if nxt == nil then
            -- A host-class base deferred past a require cycle (see ktox_defer_base): the name is
            -- on the class, and by any call time the base global is there.
            local deferred = rawget(c, "__ktox_base_name")
            if deferred ~= nil then
                nxt = _G[deferred]
                if type(nxt) == "table" then rawset(c, "__base__", nxt) else nxt = nil end
            end
        end
        if nxt == nil then
            local cmt = getmetatable(c)
            if cmt ~= nil then
                nxt = cmt.__index
                if type(nxt) == "function" and cmt.__ktox_base_name ~= nil then
                    nxt = _G[cmt.__ktox_base_name]
                    if nxt ~= nil then cmt.__index = nxt end
                end
            end
        end
        if nxt == c then break end
        c = nxt
    end
    -- LAST RESORT: an instance the HOST created, whose class is reachable only through the
    -- host's own dispatch. A Dota lua modifier is the case that matters — the engine hands
    -- back a handle whose metatable does not expose the lua class as a plain table, so the
    -- rawget walk above sees nothing, and every is-check against it was silently false.
    -- METHOD CALLS on those handles work, which proves an indexed read reaches the class; so
    -- ask the object the ordinary way rather than picking its metatable apart. A plain table
    -- answers nil here and is unaffected.
    --
    -- Asked ONCE per host metatable and class: the host's dispatch is the class's, shared by every
    -- instance it makes (a Dota modifier's metatable is set per class, ktox-dota's engine model),
    -- and the answer does not change once the class is loaded. pocket2 asks its passives capability
    -- questions hundreds of times per AI decision, most answering false, and each answer was two
    -- pcalls of two fresh closures (~700 pcalls per decision); now it is one indexed read per
    -- (metatable, class), and a table read after that.
    local answers = _ktox_host_answers[mt]
    if answers == nil then
        answers = {}
        _ktox_host_answers[mt] = answers
    end
    local answer = answers[cls]
    if answer ~= nil then return answer end
    answer = false
    local ok, viaIndex, viaName = pcall(ktox_host_class_info, obj)
    if ok then
        if type(viaIndex) == "table" and wantInterface ~= nil then
            for i = 1, #viaIndex do
                if viaIndex[i] == wantInterface then answer = true break end
            end
        end
        if not answer and viaName ~= nil and viaName == rawget(cls, "__ktox_class_name") then answer = true end
    end
    answers[cls] = answer
    return answer
end

-- An object of its own: an `Any()`, an `object {}` (core's PLAIN_OBJECT), and an object expression with members, which
-- are its fields. Its class keeps ktox_anyEquals and ktox_hashCode from reading it as a record or a collection, so it is
-- equal only to itself - unless it overrides equals, which then decides: an object expression that does carries
-- `__ktox_equals = true` beside its members, since a member named equals may be an overload `==` never calls.
ktox_Object = {}
ktox_Object.__index = ktox_Object
ktox_Object.__ktox_eq = function(a, b)
    if rawequal(a, b) then return true end
    if type(a) == "table" and rawget(a, "__ktox_equals") == true then return a.equals(a, b) == true end
    return false
end
function ktox_object(members)
    return setmetatable(members or {}, ktox_Object)
end

-- A class the RUNTIME defines (core's NATIVE_CLASS_CHECK): the table the runtime holds under `name` (a dotted name walks
-- the globals), or nil where it has none. An engine binds each of its classes as a global table its instances reach
-- through their metatables' __index chain - dota's own HasBaseClass (scripts/vscripts/game/gameinit.lua) walks that
-- chain to the class table, and its gameinit installs CDOTA_BaseNPC.IsBaseNPC over CBaseEntity.IsBaseNPC on the tables
-- themselves - so ktox_isinstance's walk answers for one as it does for a ktox class.
local function ktox_nativeClass(name)
    local found = _G
    for part in string.gmatch(name, "[^.]+") do
        if type(found) ~= "table" then return nil end
        found = found[part]
    end
    if type(found) ~= "table" then return nil end
    return found
end

-- `v is C` against such a class: false where the runtime has no class of that name, as the check always answered.
function ktox_isNative(v, name)
    if v == nil or v == ktox_null then return false end
    local cls = ktox_nativeClass(name)
    if cls == nil then return false end
    return ktox_isinstance(v, cls)
end

-- `v as? C` against such a class: the value where the runtime has no class of that name, as the cast always answered.
function ktox_asNative(v, name)
    if v == nil or v == ktox_null then return nil end
    local cls = ktox_nativeClass(name)
    if cls == nil or ktox_isinstance(v, cls) then return v end
    return nil
end

-- -------------------------------------------------------------------------
-- fun interface objects
-- -------------------------------------------------------------------------
-- A function value converted to a `fun interface` (a SAM conversion) is an OBJECT in Kotlin: the interface's one
-- abstract method runs the function, so a call through the interface is a method call whatever made the value.
--   method     the method's emitted name
--   vararg_at  the 0-based index of the method's vararg parameter, or -1: the method takes those arguments listed,
--              the function takes them as one array
--   interfaces the interface names `is` answers to
-- The interface's default members, if any, are laid onto the object by the emission.
local ktox_sam_unpack = table.unpack or unpack
function ktox_sam(fn, method, vararg_at, interfaces)
    local object = { __ktox_interfaces = interfaces }
    if vararg_at < 0 then
        object[method] = function(_, ...) return fn(...) end
    else
        object[method] = function(_, ...)
            local n = select("#", ...)
            local given = { ... }
            local rest = {}
            for i = vararg_at + 1, n do rest[i - vararg_at] = given[i] end
            given[vararg_at + 1] = rest
            return fn(ktox_sam_unpack(given, 1, vararg_at + 1))
        end
    end
    return object
end

-- A `fun interface` value handed to a native, which calls a FUNCTION: the value's method, bound to it.
function ktox_sam_fn(object, method)
    if object == nil then return nil end
    return function(...) return object[method](object, ...) end
end

-- -------------------------------------------------------------------------
-- Deferred native-class extension installs
-- -------------------------------------------------------------------------
-- Extensions on HOST class tables (`function CDOTA_BaseNPC:valid()`) can load before the
-- host defines the class global (engine VMs create them at different times, and foreign
-- VMs never do). The emission installs immediately when the global exists, else registers
-- here; ktox_flush_global_installs retries at safe points (the dota runtime calls it from
-- its engine-lifecycle hooks, by which time entities — and their classes — exist).
ktox_pending_global_installs = ktox_pending_global_installs or {}

function ktox_defer_global_install(globalName, installer)
    table.insert(ktox_pending_global_installs, { globalName, installer })
end

function ktox_flush_global_installs()
    if #ktox_pending_global_installs == 0 then return end
    local remaining = {}
    for _, entry in ipairs(ktox_pending_global_installs) do
        if _G[entry[1]] ~= nil then
            entry[2]()
        else
            table.insert(remaining, entry)
        end
    end
    ktox_pending_global_installs = remaining
end

-- -------------------------------------------------------------------------
-- Range constructors
-- -------------------------------------------------------------------------

-- A range's own bounds, beside the array of its elements: Kotlin prints `1..4` and `10 downTo 1 step 3`, which the
-- elements alone cannot say (an empty range has none). Weak-keyed, so a dropped range leaves nothing behind, and the
-- array itself is exactly the list it always was.
local _ktox_ranges = setmetatable({}, {__mode = "k"})

local function ktox_markRange(t, first, last, step)
    _ktox_ranges[t] = {first = first, last = last, step = step}
    return t
end

-- A range's `first`, `last` and `step` as Kotlin reports them, off the mark: an empty range has bounds and no
-- elements (`(1..0).last` is 0), and `step` is signed (a `downTo` walks by a negative one). Off the array where
-- the value is a plain list (a range handed on as one has no mark to read).
function ktox_rangeFirst(t)
    local r = _ktox_ranges[t]
    if r ~= nil then return r.first end
    return unbox(t[1])
end

function ktox_rangeLast(t)
    local r = _ktox_ranges[t]
    if r ~= nil then return r.last end
    return unbox(t[#t])
end

function ktox_rangeStepOf(t)
    local r = _ktox_ranges[t]
    if r ~= nil then return r.step end
    return 1
end

-- Kotlin's toString of a range or progression, or nil when [t] is none.
function ktox_rangeText(t)
    local r = _ktox_ranges[t]
    if r == nil then return nil end
    if r.step == 1 then return tostring(r.first) .. ".." .. tostring(r.last) end
    if r.step > 0 then return tostring(r.first) .. ".." .. tostring(r.last) .. " step " .. tostring(r.step) end
    return tostring(r.first) .. " downTo " .. tostring(r.last) .. " step " .. tostring(-r.step)
end

-- ktox_range: builds an array of integers [start, stop] (inclusive both ends).
-- Equivalent to Kotlin's `start..stop` in expression position.
function ktox_range(start, stop)
    local t, n = {}, 0
    for i = start, stop do n = n + 1; t[n] = i end
    return ktox_markRange(t, start, stop, 1)
end

-- ktox_rangeUntil: builds an array of integers [start, stop) (exclusive upper bound).
-- Equivalent to Kotlin's `start until stop`, the IntRange start..stop-1.
function ktox_rangeUntil(start, stop)
    local t, n = {}, 0
    for i = start, stop - 1 do n = n + 1; t[n] = i end
    return ktox_markRange(t, start, stop - 1, 1)
end

-- `range step n` as a VALUE: every n-th value of the range's array (a `for` over one is the counted loop).
function ktox_rangeStep(t, step)
    if step <= 0 then ktox_throw("IllegalArgumentException", "Step must be positive, was: " .. tostring(step) .. ".") end
    local r, n = {}, 0
    for i = 1, #t, step do n = n + 1; r[n] = t[i] end
    local source = _ktox_ranges[t]
    if source ~= nil then
        -- Kotlin's progression keeps its first, walks the source's way, and ends on the last value it reaches.
        local last = source.last
        if n > 0 then last = r[n] end
        ktox_markRange(r, source.first, last, source.step > 0 and step or -step)
    end
    return r
end

-- ktox_rangeDownTo: builds an array of integers [start, stop] in descending order.
-- Equivalent to Kotlin's `start downTo stop`.
function ktox_rangeDownTo(start, stop)
    local t, n = {}, 0
    for i = start, stop, -1 do n = n + 1; t[n] = i end
    return ktox_markRange(t, start, stop, -1)
end

-- -------------------------------------------------------------------------
-- Iteration / side-effects
-- -------------------------------------------------------------------------

-- forEach: calls fn(value) for each element.
-- repeat(times) { it -> … }: Kotlin's top-level repeat - runs fn `times` times with the
-- 0-based iteration index. (`repeat` itself is a Lua keyword, hence the helper name.)
function ktox_repeat_n(times, fn)
    for i = 0, times - 1 do
        fn(i)
    end
end
function ktox_forEach(t, fn)
    for i = 1, #t do fn(unbox(t[i])) end
end

-- forEachIndexed: calls fn(index, value) for each element (KOTLIN 0-based index, #93).
function ktox_forEachIndexed(t, fn)
    for i = 1, #t do fn(i - 1, unbox(t[i])) end
end

-- -------------------------------------------------------------------------
-- Mutation (MutableList / MutableCollection in-place ops)
-- -------------------------------------------------------------------------

-- add: MutableList.add(element) or add(index, element). The index form is
-- 0-based in Kotlin, so it is shifted to Lua's 1-based table.insert. Returns true.
-- The two forms are told apart by how many arguments were PASSED, not by whether the second one is
-- nil: `add(0, null)` inserts a null at 0, and reading the arity as "one argument" appended the INDEX.
function ktox_add(t, ...)
    local a, b = ...
    if select("#", ...) < 2 then
        table.insert(t, box(a))
    else
        table.insert(t, a + 1, box(b))
    end
    return true
end

-- addUnique: Kotlin MutableSet.add — appends only when absent (Set semantics on the
-- insertion-ordered array representation). Returns true when the element was added.
-- The optional trailing `eq` is the structural comparer gated sites pass (see ktox_hasBy).
function ktox_addUnique(t, value, eq)
    local v = box(value)
    local n = #t
    -- A sorted set (sortedSetOf, toSortedSet) takes the element where its comparer puts it, and holds one of what
    -- the comparer cannot tell apart.
    local cmp = _ktox_sorted[t]
    if cmp ~= nil then
        local at, held = ktox_sortedPosition(t, n, v, cmp)
        if held then return false end
        table.insert(t, at, v)
        return true
    end
    for i = 1, n do
        if slotEq(t[i], v, eq) then return false end
    end
    table.insert(t, v)
    return true
end

-- addAllUnique: Kotlin MutableSet.addAll — appends each ABSENT element, answering whether the set
-- changed. ktox_addAll is the LIST face and appends blindly, so a Set receiver double-inserted
-- even scalars: add(1) then addAll(listOf(1, 2)) answered size 3 where Kotlin answers 2.
-- The optional trailing `eq` is the structural comparer gated sites pass (see ktox_hasBy).
function ktox_addAllUnique(t, other, eq)
    local changed = false
    for i = 1, #other do
        if ktox_addUnique(t, other[i], eq) then changed = true end
    end
    return changed
end

-- plusUnique: Kotlin `Set + element` — a COPY with the element appended only when absent. ktox_plus
-- is the list face and appends blindly, so `setOf(1) + 1` answered 2 elements where Kotlin
-- answers 1.
function ktox_plusUnique(t, elem, eq)
    local n = #t
    local r = {}
    local v = box(elem)
    for i = 1, n do r[i] = t[i] end
    for i = 1, n do
        if slotEq(r[i], v, eq) then return ktox_markSet(r) end
    end
    r[n + 1] = v
    return ktox_markSet(r)
end

-- add / addAll through a type that does not say whether the collection is a list or a set (a MutableCollection): the
-- member is the value's own, so a set keeps one of each and a list takes every one.
function ktox_addEither(t, value, eq)
    if _ktox_sets[t] then return ktox_addUnique(t, value, eq) end
    return ktox_add(t, value)
end

function ktox_addAllEither(t, other, eq)
    if _ktox_sets[t] then return ktox_addAllUnique(t, other, eq) end
    return ktox_addAll(t, other)
end

-- setOf/mutableSetOf: builds an insertion-ordered array WITHOUT duplicates (Set semantics).
-- Takes the elements as ONE table literal: a vararg call breaks past ~200 elements
-- ("function or expression too complex" — Lua 5.1's per-call register limit), while a
-- table constructor has no such limit (KTOX-ISSUES #56).
function ktox_setOf(input, eq)
    local r, n = {}, 0
    for i = 1, #input do
        local v = input[i]
        local seen = false
        for j = 1, n do
            if slotEq(r[j], v, eq) then seen = true; break end
        end
        if not seen then n = n + 1; r[n] = v end
    end
    return ktox_markSet(r)
end

-- hasBy: membership under an explicit COMPARER — Kotlin's `contains` for elements that compare
-- structurally. The lua twin of the JS runtime's ktox_hasBy: the comparer's own first leg is
-- identity, so one scan answers both faces. Gated sites pass the emitted `<Class>.__ktox_eq`
-- (or ktox_deepEquals for collection-typed elements); ungated sites never route here.
function ktox_hasBy(t, value, eq)
    local v = box(value)
    local cmp = _ktox_sorted[t]
    if cmp ~= nil then
        local _, held = ktox_sortedPosition(t, #t, v, cmp)
        return held
    end
    for i = 1, #t do
        if slotEq(t[i], v, eq) then return true end
    end
    return false
end

-- union / intersect / subtract: Kotlin's Set algebra. All three answer a SET, so all three DEDUPE.
--
-- These were in no registry at all, so they were never stamped and both emitters fell through to raw
-- text: `union(a, b)` was a nil global, `a:union(b)` a nil method. A plain concat is NOT an
-- acceptable stand-in — ktox_plus on two set-shaped arrays answers 4 elements where Kotlin answers 3.
-- The results stay INSERTION-ORDERED, matching Kotlin's LinkedHashSet contract.
-- With a comparer the seen/keep/drop tables cannot serve — a table KEY is raw identity and never
-- consults anything — so each helper's gated face scans instead. The identity-keyed tables stay
-- the ungated fast path.
function ktox_union(a, b, eq)
    if eq ~= nil then
        local r, n = {}, 0
        for i = 1, #a do
            local v = a[i]
            if not ktox_hasBy(r, v, eq) then n = n + 1; r[n] = v end
        end
        for i = 1, #b do
            local v = b[i]
            if not ktox_hasBy(r, v, eq) then n = n + 1; r[n] = v end
        end
        return ktox_markSet(r)
    end
    local r, n = {}, 0
    local seen = {}
    for i = 1, #a do
        local v = a[i]
        if not seen[v] then seen[v] = true; n = n + 1; r[n] = v end
    end
    for i = 1, #b do
        local v = b[i]
        if not seen[v] then seen[v] = true; n = n + 1; r[n] = v end
    end
    return ktox_markSet(r)
end

function ktox_intersect(a, b, eq)
    if eq ~= nil then
        local r, n = {}, 0
        for i = 1, #a do
            local v = a[i]
            if ktox_hasBy(b, v, eq) and not ktox_hasBy(r, v, eq) then n = n + 1; r[n] = v end
        end
        return ktox_markSet(r)
    end
    local keep = {}
    for i = 1, #b do keep[b[i]] = true end
    local r, n = {}, 0
    local seen = {}
    for i = 1, #a do
        local v = a[i]
        if keep[v] and not seen[v] then seen[v] = true; n = n + 1; r[n] = v end
    end
    return ktox_markSet(r)
end

function ktox_subtract(a, b, eq)
    if eq ~= nil then
        local r, n = {}, 0
        for i = 1, #a do
            local v = a[i]
            if not ktox_hasBy(b, v, eq) and not ktox_hasBy(r, v, eq) then n = n + 1; r[n] = v end
        end
        return ktox_markSet(r)
    end
    local drop = {}
    for i = 1, #b do drop[b[i]] = true end
    local r, n = {}, 0
    local seen = {}
    for i = 1, #a do
        local v = a[i]
        if not drop[v] and not seen[v] then seen[v] = true; n = n + 1; r[n] = v end
    end
    return ktox_markSet(r)
end

-- containsAll: true when every element of `other` is present in `t`.
function ktox_containsAll(t, other, eq)
    for i = 1, #other do
        local found = false
        for j = 1, #t do
            if slotEq(t[j], other[i], eq) then found = true; break end
        end
        if not found then return false end
    end
    return true
end

-- listOfNotNull: the elements, in order, minus the nils. VARARGS rather than the table
-- literal every other constructor uses — `{a, nil, c}` has an undefined length in lua, so a
-- table could not tell "dropped a nil" from "the list ends here"; select("#", ...) can.
function ktox_listOfNotNull(...)
    local r, n = {}, 0
    for i = 1, select("#", ...) do
        local v = select(i, ...)
        if v ~= nil and v ~= ktox_null then n = n + 1; r[n] = v end
    end
    return r
end

-- addAll: appends every element of `other` to `t`, or puts them in at a 0-based index (`addAll(index, elements)`).
-- Answers whether the list changed.
function ktox_addAll(t, other, elements)
    if elements ~= nil then
        local at = other
        if at < 0 or at > #t then
            ktox_throw("IndexOutOfBoundsException", "Index: " .. tostring(at) .. ", Size: " .. tostring(#t))
        end
        for i = 1, #elements do table.insert(t, at + i, elements[i]) end
        return #elements > 0
    end
    for i = 1, #other do table.insert(t, other[i]) end
    return #other > 0
end

-- remove: removes the first element equal to `value`. Returns true if found.
function ktox_remove(t, value, eq)
    local v = box(value)
    local cmp = _ktox_sorted[t]
    if cmp ~= nil then
        local at, held = ktox_sortedPosition(t, #t, v, cmp)
        if held then table.remove(t, at) end
        return held
    end
    for i = 1, #t do
        if slotEq(t[i], v, eq) then
            table.remove(t, i)
            return true
        end
    end
    return false
end

-- removeAt: removes the element at a 0-based index and returns it.
-- removeFirst/removeLast: Kotlin THROWS NoSuchElementException on an empty list;
-- the OrNull variants answer nil.
function ktox_removeFirst(t)
    if #t == 0 then ktox_throw("NoSuchElementException", "List is empty.") end
    return unbox(table.remove(t, 1))
end

function ktox_removeFirstOrNull(t)
    if #t == 0 then return nil end
    return unbox(table.remove(t, 1))
end

function ktox_removeLast(t)
    if #t == 0 then ktox_throw("NoSuchElementException", "List is empty.") end
    return unbox(table.remove(t))
end

function ktox_removeLastOrNull(t)
    if #t == 0 then return nil end
    return unbox(table.remove(t))
end

function ktox_removeAt(t, index)
    return unbox(table.remove(t, index + 1))
end

-- removeKey: Kotlin MutableMap.remove(key) — deletes BY KEY and returns the previous value
-- (or nil). The array-backed ktox_remove scans for an equal VALUE and silently no-ops on a
-- hash-part map (KTOX-ISSUES #54); map-typed receivers route here instead.
function ktox_removeKey(t, key, eq)
    if eq ~= nil then
        local k = ktox_entryBy(t, key, eq)
        if k == nil then return nil end
        key = k
    end
    local prev = unbox(t[key])
    t[key] = nil
    -- Compact the ordered-map sidecar, so a re-added key APPENDS — remove-then-re-put moves
    -- the key to the end, which is LinkedHashMap's contract. O(n) list scan; maps are small.
    local mt = getmetatable(t)
    local kset = type(mt) == "table" and rawget(mt, "__ktox_kset") or nil
    if kset ~= nil and kset[key] ~= nil then
        kset[key] = nil
        local keys = mt.__ktox_keys
        for i = 1, #keys do
            if keys[i] == key then table.remove(keys, i) break end
        end
    end
    return prev
end

-- clear: empties the container in place, preserving the table reference. Wipes EVERY key
-- (pairs), not just the array part: MutableMap.clear routes here too, and `#t`-based
-- clearing left a map's hash part fully populated (KTOX-ISSUES #54).
function ktox_clear(t)
    for k in pairs(t) do t[k] = nil end
    local mt = getmetatable(t)
    if type(mt) == "table" and rawget(mt, "__ktox_keys") ~= nil then
        mt.__ktox_keys = {}
        mt.__ktox_kset = {}
    end
end

-- -------------------------------------------------------------------------
-- Transformation
-- -------------------------------------------------------------------------

-- map: returns a new table with fn(value) applied to each element.
function ktox_map(t, fn)
    local n = #t
    local r = {}
    for i = 1, n do r[i] = box(fn(unbox(t[i]))) end
    return r
end

-- mapIndexed: like map but fn receives (index, value) — KOTLIN 0-based index (#93).
function ktox_mapIndexed(t, fn)
    local n = #t
    local r = {}
    for i = 1, n do r[i] = box(fn(i - 1, unbox(t[i]))) end
    return r
end

-- filter: returns a new table containing elements where fn(value) is truthy.
function ktox_filter(t, fn)
    local r, n = {}, 0
    for i = 1, #t do
        local v = t[i]
        if fn(unbox(v)) then n = n + 1; r[n] = v end
    end
    return r
end

-- filterIndexed: like filter but fn receives (index, value) — KOTLIN 0-based index (#93).
function ktox_filterIndexed(t, fn)
    local r, n = {}, 0
    for i = 1, #t do
        local v = t[i]
        if fn(i - 1, unbox(v)) then n = n + 1; r[n] = v end
    end
    return r
end

-- filterNotNull: returns a new table with all nil values removed.
function ktox_filterNotNull(t)
    local r, n = {}, 0
    for i = 1, #t do
        local v = t[i]
        if v ~= nil and v ~= ktox_null then n = n + 1; r[n] = v end
    end
    return r
end

-- mapNotNull: maps each element with fn and returns a new table with nil results removed.
function ktox_mapNotNull(t, fn)
    local r, n = {}, 0
    for i = 1, #t do
        local v = fn(unbox(t[i]))
        if v ~= nil then n = n + 1; r[n] = v end
    end
    return r
end

-- flatMap: maps each element to a table with fn, then flattens one level.
function ktox_flatMap(t, fn)
    local r, n = {}, 0
    for i = 1, #t do
        local inner = fn(unbox(t[i]))
        for j = 1, #inner do n = n + 1; r[n] = inner[j] end
    end
    return r
end

-- flatten: flattens one level of nested tables.
function ktox_flatten(t)
    local r, n = {}, 0
    for i = 1, #t do
        local inner = t[i]
        for j = 1, #inner do n = n + 1; r[n] = inner[j] end
    end
    return r
end

-- -------------------------------------------------------------------------
-- Aggregation / folding
-- -------------------------------------------------------------------------

-- fold: reduces the table with an initial accumulator value.
-- fn receives (accumulator, value).
function ktox_fold(t, init, fn)
    local acc = init
    for i = 1, #t do acc = fn(acc, unbox(t[i])) end
    return acc
end

-- reduce: folds using the first element as the initial accumulator.
-- fn receives (accumulator, value).
function ktox_reduce(t, fn)
    -- Kotlin raises on an empty collection; answering nil made "nothing to reduce" and "reduced to
    -- null" the same value, and only one of them is a bug in the caller.
    if #t == 0 then
        ktox_throw("UnsupportedOperationException", "Empty collection can't be reduced.")
    end
    local acc = t[1]
    for i = 2, #t do acc = fn(acc, unbox(t[i])) end
    return acc
end

-- sum: sum of a numeric sequence.
function ktox_sum(t)
    local s = 0
    for i = 1, #t do s = s + t[i] end
    return s
end

-- sumOf: sum of fn(element) over the sequence.
function ktox_sumOf(t, fn)
    local s = 0
    for i = 1, #t do s = s + fn(unbox(t[i])) end
    return s
end

-- -------------------------------------------------------------------------
-- Predicates
-- -------------------------------------------------------------------------

-- any: true if fn(value) is truthy for at least one element.
-- Kotlin's no-predicate any() IS isNotEmpty(), and `next(t) ~= nil` is that contract for lists,
-- maps and a table's hash part alike. Without this branch the `for i = 1, #t` loop ran ZERO times
-- on a string-keyed map — so a NON-empty map answered false, no error — and called a NIL fn on a
-- non-empty list. ktox_count already carried the same fallback, which is what hid the divergence.
function ktox_any(t, fn)
    if fn == nil then
        if type(t) == "string" then return #t > 0 end
        return next(t) ~= nil
    end
    for i = 1, #t do if fn(unbox(t[i])) then return true end end
    return false
end

-- all: true if fn(value) is truthy for every element.
function ktox_all(t, fn)
    for i = 1, #t do if not fn(unbox(t[i])) then return false end end
    return true
end

-- none: true if fn(value) is falsy for every element.
-- The mirror of ktox_any's no-predicate contract: Kotlin's none() is isEmpty().
function ktox_none(t, fn)
    if fn == nil then
        if type(t) == "string" then return #t == 0 end
        return next(t) == nil
    end
    for i = 1, #t do if fn(unbox(t[i])) then return false end end
    return true
end

-- count: number of elements, or number matching fn when provided.
-- For strings, returns the length (#s).
function ktox_count(t, fn)
    if type(t) == "string" then return #t end
    if fn == nil then
        local n = #t
        if n > 0 then return n end
        -- t may be a string-keyed map; pairs() is safe for both cases.
        for _ in pairs(t) do n = n + 1 end
        return n
    end
    local n = 0
    for i = 1, #t do if fn(unbox(t[i])) then n = n + 1 end end
    return n
end

-- contains: true if value is present in the sequence, is a key in a map, or is
-- a substring of a string.
function ktox_contains(t, value, ignoreCase)
    if type(t) == "string" then
        -- The flag arrived in `find`'s init offset when it was rendered positionally, so the search
        -- started one character in AND stayed case-sensitive (KTOX-ISSUES #235).
        if ignoreCase then return string.lower(t):find(string.lower(value), 1, true) ~= nil end
        return t:find(value, 1, true) ~= nil
    end
    local bv = box(value)
    -- A map the runtime made is asked for the KEY, whatever its keys are: keys that count from one fill the table's
    -- array part, and it was read as a list of its values.
    if ktox_isMapValue(t) then return t[bv] ~= nil end
    local n = #t
    -- A sorted set holds what its comparer cannot tell from a member.
    local cmp = _ktox_sorted[t]
    if cmp ~= nil then
        local _, held = ktox_sortedPosition(t, n, bv, cmp)
        return held
    end
    if n > 0 then
        for i = 1, n do if t[i] == bv then return true end end
        return false
    end
    -- Empty table → false; non-empty string-keyed map → key existence check.
    if next(t) == nil then return false end
    return t[bv] ~= nil
end

-- -------------------------------------------------------------------------
-- Element access
-- -------------------------------------------------------------------------

-- find / firstOrNull: returns the first element where fn(value) is truthy, or nil.
-- Kotlin's no-predicate `firstOrNull()` is the first element (nil fn — every other member
-- of the family already tolerated it; ktox_find crashed the caller instead).
function ktox_find(t, fn)
    if fn == nil then return unbox(t[1]) end
    for i = 1, #t do
        local v = unbox(t[i])
        if fn(v) then return v end
    end
    return nil
end
ktox_firstOrNull = ktox_find

-- first: returns t[1], or the first element matching fn.
-- Kotlin THROWS NoSuchElementException on an empty receiver and on no match. The no-argument form
-- used to return t[1] — nil for an empty list — and that nil then read as a missing property
-- somewhere else entirely, which is the shape this codebase treats as worse than a throw.
function ktox_first(t, fn)
    if fn == nil then
        if #t == 0 then ktox_throw("NoSuchElementException", "List is empty.") end
        return unbox(t[1])
    end
    for i = 1, #t do
        local v = unbox(t[i])
        if fn(v) then return v end
    end
    ktox_throw("NoSuchElementException", "Collection contains no element matching the predicate.")
end

-- last: returns t[#t], or the last element matching fn. Throws on empty / no match, like Kotlin.
function ktox_last(t, fn)
    local n = #t
    if fn == nil then
        if n == 0 then ktox_throw("NoSuchElementException", "List is empty.") end
        return unbox(t[n])
    end
    for i = n, 1, -1 do
        local v = unbox(t[i])
        if fn(v) then return v end
    end
    ktox_throw("NoSuchElementException", "Collection contains no element matching the predicate.")
end

-- lastOrNull: last element matching fn, or nil.
function ktox_lastOrNull(t, fn)
    local n = #t
    if fn == nil then return unbox(t[n]) end
    for i = n, 1, -1 do
        local v = unbox(t[i])
        if fn(v) then return v end
    end
    return nil
end

-- Whether a orders before b, in the order Kotlin's own min, max and their kin compare by: a number's or a string's
-- own `<`, and ktox_compare's for everything else (a Boolean, which lua compares with nothing; a Comparable of the
-- program's, by its compareTo).
local function _ktox_less(a, b)
    local kind = type(a)
    if kind == "number" or kind == "string" then return a < b end
    return ktox_compare(a, b) < 0
end

-- minOrNull: smallest element of a list in its own order, or nil when empty.
function ktox_minOrNull(t)
    local n = #t
    if n == 0 then return nil end
    local m = t[1]
    for i = 2, n do if _ktox_less(t[i], m) then m = t[i] end end
    return m
end

-- maxOrNull: largest element of a list in its own order, or nil when empty.
function ktox_maxOrNull(t)
    local n = #t
    if n == 0 then return nil end
    local m = t[1]
    for i = 2, n do if _ktox_less(m, t[i]) then m = t[i] end end
    return m
end

-- minByOrNull: element with the smallest fn(element) key, or nil when empty.
function ktox_minByOrNull(t, fn)
    local n = #t
    if n == 0 then return nil end
    local best = unbox(t[1])
    local bestKey = fn(best)
    for i = 2, n do
        local v = unbox(t[i]); local k = fn(v)
        if _ktox_less(k, bestKey) then best = v; bestKey = k end
    end
    return best
end

-- maxByOrNull: element with the largest fn(element) key, or nil when empty.
function ktox_maxByOrNull(t, fn)
    local n = #t
    if n == 0 then return nil end
    local best = unbox(t[1])
    local bestKey = fn(best)
    for i = 2, n do
        local v = unbox(t[i]); local k = fn(v)
        if _ktox_less(bestKey, k) then best = v; bestKey = k end
    end
    return best
end

-- -------------------------------------------------------------------------
-- Ordering / deduplication
-- -------------------------------------------------------------------------

-- distinct: returns a copy with duplicate values removed (first occurrence wins).
function ktox_distinct(t, eq)
    -- Scanned with `==`, not marked in a `seen` table: a table KEY is raw identity and never
    -- consults `__eq`, so two equal data-class instances both survived here while `setOf` and
    -- `contains` — which do use `==` — agreed they were one. Two spellings of one question
    -- disagreeing inside a single runtime. The optional trailing `eq` is the structural comparer
    -- gated sites pass — the only face a metatable-less wire value can compare through.
    local r, n = {}, 0
    for i = 1, #t do
        local v, found = t[i], false
        for j = 1, n do
            if slotEq(r[j], v, eq) then found = true break end
        end
        if not found then n = n + 1; r[n] = v end
    end
    return r
end

-- reversed: returns a new table with elements in reverse order, or a reversed string.
function ktox_reversed(t)
    if type(t) == "string" then return t:reverse() end
    local n = #t
    local r = {}
    for i = 1, n do r[i] = t[n - i + 1] end
    return r
end

-- sortedBy: returns a sorted copy keyed by fn(element) ascending.
-- STABLE sort core: Kotlin's sorted*/sortedWith are STABLE (equal elements keep their
-- source order) but lua's table.sort is NOT — sort an index array with an index
-- tie-break, then project (#145: sort ties were nondeterministic).
-- ktox_compare: the THREE-WAY natural-order comparison every default sort path uses.
--
-- It prefers a user `compareTo` — a `class Card(val cost: Int) : Comparable<Card>` transpiles to a
-- table with a `compareTo` METHOD, and comparing two of those with `<` raises "attempt to compare
-- __lt on table and table" (in JS the same comparison is silently FALSE both ways, so the sort became
-- a no-op). Falls back to `<`/`>` for numbers, strings and anything carrying __lt. A Boolean orders false before
-- true, as Kotlin's does, where lua compares no two booleans ("attempt to compare two boolean values").
function ktox_compare(a, b)
    if type(a) == "table" and type(a.compareTo) == "function" then return a:compareTo(b) end
    if a == b then return 0 end
    if type(a) == "boolean" then return a and 1 or -1 end
    if a < b then return -1 end
    return 1
end

-- The order is asked of the elements as the program holds them: a null slot is the sentinel, and handed on as it was
-- a selector's `it ?: 0` read the sentinel as a value and failed on it.
function ktox_stable_sorted(t, less)
    local n = #t
    local ord = {}
    for i = 1, n do ord[i] = i end
    table.sort(ord, function(a, b)
        local x, y = unbox(t[a]), unbox(t[b])
        if less(x, y) then return true end
        if less(y, x) then return false end
        return a < b
    end)
    local r = {}
    for i = 1, n do r[i] = t[ord[i]] end
    return r
end

function ktox_sortedBy(t, fn)
    return ktox_stable_sorted(t, function(a, b) return ktox_compare(fn(a), fn(b)) < 0 end)
end

-- sortedByDescending: returns a sorted copy keyed by fn(element) descending.
function ktox_sortedByDescending(t, fn)
    return ktox_stable_sorted(t, function(a, b) return ktox_compare(fn(a), fn(b)) > 0 end)
end

-- -------------------------------------------------------------------------
-- Grouping / association
-- -------------------------------------------------------------------------

-- groupBy: groups elements into a table of lists keyed by fn(element).
-- The optional trailing `eq` is the KEY comparer the construction gate names: without it a
-- structural key opened a NEW group per instance (see ktox_entryBy).
function ktox_groupBy(t, fn, eq)
    local r = ktox_mapOf()
    for i = 1, #t do
        local v = t[i]; local k = box(fn(unbox(v)))
        if eq ~= nil then k = ktox_entryBy(r, k, eq) or k end
        local g = r[k]
        if g == nil then g = {}; r[k] = g end
        g[#g + 1] = v
    end
    return r
end

-- associateBy: creates a table mapping fn(element) → element.
function ktox_associateBy(t, fn, eq)
    local r = ktox_mapOf()
    for i = 1, #t do local v = t[i]; ktox_put(r, fn(unbox(v)), v, eq) end
    return r
end

-- associateBy with a VALUE transform: `associateBy({ it.id }, { it.name })`. Its own helper, since the plain one's
-- third slot is the key comparer, which the transform used to land in.
function ktox_associateByValue(t, keyFn, valueFn, eq)
    local r = ktox_mapOf()
    for i = 1, #t do local v = unbox(t[i]); ktox_put(r, keyFn(v), valueFn(v), eq) end
    return r
end

-- zip: pairs elements from two sequences up to the shorter length.
-- Optional fn(a, b) transforms each pair; otherwise returns {a, b} tables.
function ktox_zip(t1, t2, fn)
    local n = math.min(#t1, #t2)
    local r = {}
    if fn == nil then
        -- A Pair is a Kotlin value, not a slot: it holds the null itself, and its arity is what prints it.
        for i = 1, n do r[i] = ktox_pairOf(unbox(t1[i]), unbox(t2[i])) end
    else
        for i = 1, n do r[i] = box(fn(unbox(t1[i]), unbox(t2[i]))) end
    end
    return r
end

-- -------------------------------------------------------------------------
-- Slicing / building
-- -------------------------------------------------------------------------

-- toList: returns a shallow copy of the sequence.
function ktox_toList(t)
    local n = #t
    local r = {}
    for i = 1, n do r[i] = t[i] end
    return r
end

-- idiv: Kotlin integer division (Int / Int). Lua's `/` is always floating-point, but Kotlin truncates
-- toward zero (7/2 == 3, -7/2 == -3). Emitted by the transpiler only when both operands are statically
-- integer-typed, so the inputs are whole numbers; this just removes the fractional part toward zero.
-- Kotlin's Int is 32 bits and its arithmetic WRAPS: `Int.MAX_VALUE + 1` is -2147483648 and `100000 * 100000`
-- is 1410065408. A lua number is a double, which holds the un-wrapped result exactly up to 2^53 and so answered a
-- plausible number Kotlin never produces - silently. The emitter wraps every Int `+ - /`, unary minus and `++`/`--`
-- through this (core says which operations are an Int's); a sum or difference of two int32s is exact in a double,
-- so wrapping it is exact too.
function ktox_wrap32(x)
    x = x % 4294967296
    if x >= 2147483648 then return x - 4294967296 end
    return x
end

-- A Long's bitwise operations (core's LONG_BITWISE). A Long is 64 bits and lua's bit library 32: the value is split
-- into its signed high and unsigned low words, each combined with the library, and joined back - exact for every
-- Long a lua number holds exactly (|v| < 2^53, documented). Shifts use the count's low six bits, as Kotlin's do.
local _KTOX_W = 4294967296
local function _ktox_long_words(v)
    local lo = v % _KTOX_W
    return (v - lo) / _KTOX_W, lo
end
local function _ktox_long_join(hi, lo)
    return bit.tobit(hi) * _KTOX_W + (lo % _KTOX_W)
end
function ktox_long_and(a, b)
    local ah, al = _ktox_long_words(a)
    local bh, bl = _ktox_long_words(b)
    return _ktox_long_join(bit.band(ah, bh), bit.band(al, bl))
end
function ktox_long_or(a, b)
    local ah, al = _ktox_long_words(a)
    local bh, bl = _ktox_long_words(b)
    return _ktox_long_join(bit.bor(ah, bh), bit.bor(al, bl))
end
function ktox_long_xor(a, b)
    local ah, al = _ktox_long_words(a)
    local bh, bl = _ktox_long_words(b)
    return _ktox_long_join(bit.bxor(ah, bh), bit.bxor(al, bl))
end
function ktox_long_shl(v, n)
    local r = v * 2 ^ (n % 64)
    if r >= 9223372036854775808 or r < -9223372036854775808 then r = (r + 9223372036854775808) % 18446744073709551616 - 9223372036854775808 end
    return r
end
function ktox_long_shr(v, n)
    return math.floor(v / 2 ^ (n % 64))
end
function ktox_long_ushr(v, n)
    n = n % 64
    if n == 0 then return v end
    local hi, lo = _ktox_long_words(v)
    local uhi = hi % _KTOX_W
    if n >= 32 then return math.floor(uhi / 2 ^ (n - 32)) end
    return math.floor(uhi / 2 ^ n) * _KTOX_W + (uhi % 2 ^ n) * 2 ^ (32 - n) + math.floor(lo / 2 ^ n)
end

-- An Int PRODUCT can reach 2^62, past what a double holds exactly, so it cannot be wrapped after the fact: the
-- rounding has already happened. Multiplying in 16-bit halves keeps every partial product below 2^32, exact, and
-- the low 32 bits of the true product fall out of them - which is what Kotlin keeps.
function ktox_imul(a, b)
    a = a % 4294967296
    b = b % 4294967296
    local ah, al = math.floor(a / 65536), a % 65536
    local bh, bl = math.floor(b / 65536), b % 65536
    local low = al * bl
    local mid = ((ah * bl + al * bh) % 65536) * 65536
    return ktox_wrap32(low + mid)
end

function ktox_idiv(a, b)
    -- Kotlin's Int `/ 0` throws ArithmeticException. `a / 0` in lua is inf, and math.floor(inf) is
    -- inf, so the old body answered a value that poisons every downstream computation and prints
    -- as "inf" three frames from the cause.
    if b == 0 then ktox_throw("ArithmeticException", "/ by zero") end
    local q = a / b
    if q >= 0 then
        return math.floor(q)
    else
        -- `+ 0`: ceil(-0.33) is -0, which LuaJIT prints as "-0"; an Int has no negative zero.
        return math.ceil(q) + 0
    end
end

-- rem: Kotlin's `%` / `rem`. Lua's native `%` is FLOORED (the result takes the DIVISOR's sign);
-- Kotlin's is TRUNCATED (it takes the DIVIDEND's sign). `-7 % 3` is 2 in lua and -1 in Kotlin, and
-- `7 % -3` is -2 in lua and 1 in Kotlin — the emitter used to pass `%` straight through, so every
-- remainder of a negative operand was silently wrong. Kotlin's Double `rem` is truncated too, so
-- ONE helper serves both and the emitter routes every `%`, integral or not.
--
-- math.fmod is C fmod, i.e. exactly truncated, on 5.1 through 5.4.
function ktox_rem(a, b)
    if b == 0 then ktox_throw("ArithmeticException", "/ by zero") end
    return math.fmod(a, b)
end

-- irem: `%` of two integers. fmod of a negative dividend that divides exactly is -0, which LuaJIT prints as "-0";
-- `+ 0` is +0 for it, and an Int or a Long has no negative zero.
function ktox_irem(a, b)
    if b == 0 then ktox_throw("ArithmeticException", "/ by zero") end
    return math.fmod(a, b) + 0
end

-- mod: Kotlin's `Int.mod`/`Double.mod` — FLOORED, which is precisely what lua's native `%` already
-- is. The two Kotlin functions differ in sign for exactly the negative operands people reach for
-- `mod` to get: `(-7).mod(3)` is 2 where `(-7) % 3` is -1.
function ktox_mod(a, b)
    if b == 0 then ktox_throw("ArithmeticException", "/ by zero") end
    return a % b
end

-- isNaN / isInfinite / isFinite: Kotlin's Double/Float predicates. `x ~= x` inline would read the
-- receiver TWICE, so these are helpers rather than inline expressions.
function ktox_isNaN(v)
    return v ~= v
end

function ktox_isInfinite(v)
    return v == math.huge or v == -math.huge
end

function ktox_isFinite(v)
    return v == v and v ~= math.huge and v ~= -math.huge
end

-- toShort / toByte: Kotlin's narrowing conversions are SIGN-EXTENDING TRUNCATIONS, not clamps —
-- `40000.toShort()` is -25536. Expressed arithmetically so the helpers load on 5.1 with no `bit`
-- library.
function ktox_toShort(n)
    local r = ktox_toInt(n) % 65536
    if r >= 32768 then r = r - 65536 end
    return r
end

function ktox_toByte(n)
    local r = ktox_toInt(n) % 256
    if r >= 128 then r = r - 256 end
    return r
end

-- plus: concatenates two sequences, appends a scalar to a list, or merges maps.
-- • list + list   → concatenated list
-- • list + scalar → list with scalar appended
-- • map  + map    → merged map (right-hand entries win)
-- • map  + pair   → map with the pair {key, value} inserted
-- Statically-classified `MutableList += element`: ALWAYS appends. The kind-sniffing
-- ktox_plusAssign MAP-MERGED a string-keyed table element (a class instance) into an
-- EMPTY list, so the list stayed size 0 (#168).
function ktox_listAppend(t, v)
    local n = #t
    local r = {}
    for i = 1, n do r[i] = t[i] end
    r[n + 1] = box(v)
    return r
end

function ktox_plus(t1, t2)
    if type(t2) ~= "table" then
        -- List + scalar: append element.
        local n = #t1
        local r = {}
        for i = 1, n do r[i] = t1[i] end
        r[n + 1] = box(t2)
        return r
    end
    -- A map the runtime made says it is one (ktox_isMapValue), whatever its keys are; any other table is a map where
    -- it holds entries and nothing in its array part.
    local t2_made_map = ktox_isMapValue(t2)
    local t1_is_map = ktox_isMapValue(t1) or (#t1 == 0 and next(t1) ~= nil)
    local t2_is_map = t2_made_map or (#t2 == 0 and next(t2) ~= nil)
    if t1_is_map or t2_is_map then
        -- At least one operand is a string-keyed map: perform map merge.
        -- This also covers the edge case of an empty map + a map (e.g. {} + mapOf("a" to 1)).
        local r = ktox_mapOf()
        for k, v in ktox_mpairs(t1) do r[k] = v end
        if #t2 > 0 and not t2_made_map then
            -- t2 is a Pair represented as {key, value}.
            r[box(t2[1])] = box(t2[2])
        else
            for k, v in ktox_mpairs(t2) do r[k] = v end
        end
        return r
    end
    -- List + List (default).
    local n1 = #t1
    local r = {}
    for i = 1, n1 do r[i] = t1[i] end
    for i = 1, #t2 do r[n1 + i] = t2[i] end
    return r
end

-- mapPlus: explicitly map + pair/map operation.
-- Use this (emitted by the transpiler) when the left-hand side is known to be
-- a map at compile time, including the empty-map case that ktox_plus cannot
-- distinguish from an empty list.
-- • map + pair  → new map with the pair {key, value} inserted
-- • map + map   → new map merged (right-hand entries win)
function ktox_mapPlus(m1, m2, eq)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m1) do r[k] = v end
    if #m2 > 0 and not ktox_isMapValue(m2) then
        -- m2 is a Pair represented as {key, value}. A map keyed from one has an array part too, and says it is a map.
        ktox_put(r, m2[1], m2[2], eq)
    else
        -- m2 is another map.
        for k, v in ktox_mpairs(m2) do ktox_put(r, k, v, eq) end
    end
    return r
end

-- minus: removes an element from a list or a key from a map.
-- • list - scalar → new list without the FIRST occurrence of scalar
-- • map  - key    → new map without the given key
-- The optional trailing `eq` is the structural comparer gated sites pass: the KEY comparer for a
-- map receiver, the ELEMENT comparer for a list/set one — the emitter picks from the static type.
function ktox_minus(t, elem, eq)
    if #t == 0 or ktox_isMapValue(t) then
        -- Map: remove key.
        local r = ktox_mapOf()
        local be = box(elem)
        for k, v in ktox_mpairs(t) do
            if not slotEq(k, be, eq) then r[k] = v end
        end
        return r
    end
    -- List: Kotlin's `minus(element)` removes only the FIRST occurrence — removing all of them
    -- here answered `listOf(1, 2, 1) - 1` as {2}, a plausible list with no error anywhere. The
    -- iterable form (every occurrence of each subtrahend element) is ktox_minusAll's.
    return ktox_minusElement(t, elem, eq)
end

-- plusAssign: implements Kotlin's `+=` operator for both numeric, string, and collection types.
-- • number += number → arithmetic addition
-- • string += string → concatenation
-- • list   += element → new list with element appended  (rebinds the variable)
-- • list   += list    → concatenated list               (rebinds the variable)
-- • map    += pair    → new map with the pair inserted  (rebinds the variable)
-- • map    += map     → merged map                      (rebinds the variable)
-- Intended usage: `left = ktox_plusAssign(left, right)`
function ktox_plusAssign(left, right)
    if type(left) == "string" or type(right) == "string" then
        -- What joins a String prints as Kotlin prints it: a list as `[a, b]`, null as `null`.
        return ktox_tostring(left) .. ktox_tostring(right)
    end
    if type(left) ~= "table" then
        return left + right
    end
    -- left is a table (list or map). A map the runtime made says so; any other is told by # and next().
    if ktox_isMapValue(left) then return ktox_mapPlus(left, right) end
    if #left > 0 then
        -- Non-empty sequence: list += element or list += list
        return ktox_plus(left, right)
    end
    if next(left) ~= nil then
        -- Non-empty string-keyed map: map += pair or map += map
        return ktox_mapPlus(left, right)
    end
    -- Empty table: infer intended operation from the right-hand side.
    if type(right) == "table" then
        if #right == 0 and next(right) ~= nil then
            -- right is a non-empty string-keyed map → treat as map merge
            return ktox_mapPlus(left, right)
        end
    end
    -- Default: treat as list += element / list += list
    return ktox_plus(left, right)
end

-- minusAssign: implements Kotlin's `-=` operator for both numeric and collection types.
-- • number -= number → arithmetic subtraction
-- • list   -= element → new list with all occurrences of element removed (rebinds)
-- • map    -= key     → new map without the given key                    (rebinds)
-- Intended usage: `left = ktox_minusAssign(left, right)`
-- `list - Iterable` / `set - Iterable`: every element the right side holds, removed.
--
-- Split from ktox_minus at emit time, the way ktox_mapMinus is and for the same reason: the scalar
-- helper compares each element against the whole right-hand TABLE, so nothing ever matched and the
-- receiver came back unchanged. Equality is `==`, so a data class's own `__eq` decides.
function ktox_minusAll(t, others, eq)
    local drop, n = {}, #others
    for i = 1, n do drop[i] = others[i] end
    local r, count = {}, 0
    for i = 1, #t do
        local v, found = t[i], false
        for j = 1, n do
            if drop[j] == v or (eq ~= nil and eq(drop[j], v)) then found = true break end
        end
        if not found then count = count + 1; r[count] = v end
    end
    return r
end

function ktox_minusAssign(left, right)
    if type(left) ~= "table" then
        return left - right
    end
    return ktox_minus(left, right)
end

-- Kotlin's `require(n >= 0)` for the count-taking members. A negative count is an
-- IllegalArgumentException there; here ktox_take(-1) answered {} and ktox_drop(-1) built a table
-- whose index 1 was NIL followed by the elements — the worst shape a lua list can be in, because `#`
-- on it is undefined from then on.
local function _requireNonNegativeCount(n)
    if n < 0 then
        ktox_throw("IllegalArgumentException", "Requested element count " .. tostring(n) .. " is less than zero.")
    end
end

-- take: returns the first n elements.
function ktox_take(t, n)
    _requireNonNegativeCount(n)
    local len = math.min(n, #t)
    local r = {}
    for i = 1, len do r[i] = t[i] end
    return r
end

-- drop: returns all elements after the first n.
function ktox_drop(t, n)
    _requireNonNegativeCount(n)
    local r, j = {}, 0
    for i = n + 1, #t do j = j + 1; r[j] = t[i] end
    return r
end

-- takeLast / dropLast: the tail-anchored twins of take/drop. Absent from every registry, these
-- emitted VERBATIM (`xs:takeLast(2)` — a nil method) while `take`/`drop` right beside them lowered.
-- `#t` is read once into a local, so the receiver is walked once.
function ktox_takeLast(t, n)
    _requireNonNegativeCount(n)
    local len = #t
    local from = math.max(1, len - n + 1)
    local r, j = {}, 0
    for i = from, len do j = j + 1; r[j] = t[i] end
    return r
end

function ktox_dropLast(t, n)
    _requireNonNegativeCount(n)
    local keep = math.max(0, #t - n)
    local r = {}
    for i = 1, keep do r[i] = t[i] end
    return r
end

-- takeLastWhile / dropLastWhile: scan BACKWARDS from the end, then answer in source order.
function ktox_takeLastWhile(t, fn)
    local len = #t
    local i = len
    while i >= 1 and fn(unbox(t[i])) do i = i - 1 end
    local r, j = {}, 0
    for k = i + 1, len do j = j + 1; r[j] = t[k] end
    return r
end

function ktox_dropLastWhile(t, fn)
    local len = #t
    local i = len
    while i >= 1 and fn(unbox(t[i])) do i = i - 1 end
    local r = {}
    for k = 1, i do r[k] = t[k] end
    return r
end

-- subList: the [from, to) slice, with Kotlin's 0-based/end-exclusive bounds mapped
-- onto Lua's 1-based inclusive indexing.
--
-- Kotlin THROWS IndexOutOfBoundsException out of range; this CLAMPED with math.min, so
-- `subList(1, 9)` on a 3-element list answered the tail instead of reporting the bad bound.
-- NOTE: Kotlin's subList is a write-through VIEW of the backing list; this is a COPY, so a write
-- through the result does not reach the receiver.
function ktox_subList(t, from, to)
    local len = #t
    if from < 0 or to > len then
        ktox_throw("IndexOutOfBoundsException", "fromIndex: " .. tostring(from) ..
            ", toIndex: " .. tostring(to) .. ", size: " .. tostring(len))
    end
    if from > to then
        ktox_throw("IllegalArgumentException", "fromIndex: " .. tostring(from) .. " > toIndex: " .. tostring(to))
    end
    local r, j = {}, 0
    for i = from + 1, to do j = j + 1; r[j] = t[i] end
    return r
end

-- slice: the elements at the given INDICES — either an IntRange (inclusive of `last`, unlike a JS
-- slice's exclusive end) or any list of 0-based indices.
--
-- `slice` was in NO registry, so neither emitter lowered it and neither reject-guard saw it: lua got
-- a nil method, and JS silently COLLIDED with Array.prototype.slice, whose semantics differ in both
-- overloads.
-- A lua range is already a MATERIALIZED list of its integers (ktox_range), so both of Kotlin's
-- overloads arrive here as the same thing: a list of 0-based indices. Nothing to branch on.
function ktox_slice(t, indices)
    local len = #t
    local r, n = {}, 0
    for k = 1, #indices do
        local i = indices[k]
        if i < 0 or i >= len then
            ktox_throw("IndexOutOfBoundsException", "index: " .. tostring(i) .. ", size: " .. tostring(len))
        end
        n = n + 1; r[n] = t[i + 1]
    end
    return r
end

-- get: Kotlin's `List.get(index)` — the same read `xs[i]` lowers to, PLUS Kotlin's bound check.
-- `get` was registered only for MAP receivers, so a LIST receiver reached no lowering at all and
-- emitted `xs:get(1)`: a nil method that ALSO lost the 0→1 conversion the indexing form gets right.
function ktox_get_index(t, i)
    if i < 0 or i >= #t then
        ktox_throw("IndexOutOfBoundsException", "Index " .. tostring(i) .. " out of bounds for length " .. tostring(#t))
    end
    return unbox(t[i + 1])
end

-- getOrElse for a LIST receiver: Kotlin passes the INDEX to the default lambda, and the lambda is
-- only invoked on a miss (Kotlin's is inline and lazy).
--
-- The MAP helper ktox_getOrElse used to serve this too, reading the table at the RAW 0-based key —
-- so `listOf(3, 1, 2).getOrElse(0) { -1 }` answered -1 where Kotlin answers 3. Off by one for the
-- whole list, and getOrElse(9) coincidentally agrees, so a smoke test passes.
function ktox_getOrElseIndex(t, i, fn)
    if i >= 0 and i < #t then
        local v = t[i + 1]
        if v ~= nil then return unbox(v) end
    end
    return fn(i)
end

-- indices: the 0-based index list Kotlin's `List.indices` answers.
-- `for (i in xs.indices)` has its own (better) for-loop specialisation; this is the fallback for
-- every OTHER position, where the property read used to emit `xs.indices` — nil, and then
-- `#nil` the moment anything asked its size.
function ktox_indices(t)
    local r = {}
    for i = 1, #t do r[i] = i - 1 end
    return ktox_markRange(r, 0, #t - 1, 1)
end

-- asReversed / asList: Kotlin VIEWS over the receiver. Neither shape exists in lua, so both answer a
-- COPY — asList's is harmless (the element order and contents are identical), and asReversed's means
-- a WRITE through the result does not reach the backing list, which the emitter rejects.
function ktox_asReversed(t)
    return ktox_reversed(t)
end

-- copyOf: a copy, optionally resized. Kotlin PADS a longer copy with the element type's zero value
-- (0 / false / null) — not nil, which would make the lua list's length undefined. Only the
-- receiver's type knows which, so the call site passes it. A negative size is Kotlin/JVM's
-- NegativeArraySizeException, where the loops below silently answered an empty copy.
function ktox_copyOf(t, n, zero)
    local len = #t
    if n == nil then n = len end
    if n < 0 then
        ktox_throw("NegativeArraySizeException", tostring(n))
    end
    if zero == nil then zero = 0 end
    local r = {}
    for i = 1, math.min(n, len) do r[i] = t[i] end
    for i = len + 1, n do r[i] = zero end
    return r
end

-- copyOfRange: NOT subList's contract, though it reads like one. Kotlin/JVM checks the END first
-- (IndexOutOfBoundsException), then the ORDER (IllegalArgumentException), and only then a negative
-- START, which it reports as an ArrayIndexOutOfBoundsException -- so `copyOfRange(-1, -2)` is the
-- IllegalArgumentException, and only a clause naming ArrayIndexOutOfBoundsException (or its
-- supertypes) takes `copyOfRange(-1, 2)`.
function ktox_copyOfRange(t, from, to)
    local len = #t
    if to > len then
        ktox_throw("IndexOutOfBoundsException",
            "toIndex (" .. tostring(to) .. ") is greater than size (" .. tostring(len) .. ").")
    end
    if from > to then
        ktox_throw("IllegalArgumentException", tostring(from) .. " > " .. tostring(to))
    end
    if from < 0 then
        local supertypes = {IndexOutOfBoundsException = true, RuntimeException = true, Exception = true, Throwable = true}
        error(ktox_exception("ArrayIndexOutOfBoundsException",
            "Index " .. tostring(from) .. " out of bounds for length " .. tostring(len), supertypes), 2)
    end
    local r, j = {}, 0
    for i = from + 1, to do j = j + 1; r[j] = t[i] end
    return r
end

-- A sized factory given a negative size throws what Kotlin/JVM throws for THAT factory, which the call
-- site names (core's NEGATIVE_SIZE_EXCEPTIONS): NegativeArraySizeException for an array,
-- IllegalArgumentException for `List(n) { … }`, whose ArrayList checks its capacity. Every one used to
-- throw the latter.
function ktox_throwNegativeSize(n, negativeType)
    if negativeType == "NegativeArraySizeException" then
        ktox_throw(negativeType, tostring(n))
    end
    ktox_throw("IllegalArgumentException", "Illegal Capacity: " .. tostring(n))
end

-- initList: `List(n) { init }` / `MutableList(n) { … }` / `Array(n) { … }`. `init` receives the
-- KOTLIN 0-based index, matching every *Indexed helper here. These are FACTORY functions, not class
-- constructors — they used to emit `Array:new(3, fn)`, indexing a nil global.
function ktox_initList(n, fn, negativeType)
    if n < 0 then
        ktox_throwNegativeSize(n, negativeType)
    end
    local r = {}
    for i = 1, n do r[i] = box(fn(i - 1)) end
    return r
end

-- filledList: the no-initializer `IntArray(n)` / `BooleanArray(n)` forms, filled with the element
-- type's zero value. A table of nils has an UNDEFINED `#`, so nil is never an acceptable fill.
function ktox_filledList(n, zero, negativeType)
    if n < 0 then
        ktox_throwNegativeSize(n, negativeType)
    end
    local r = {}
    for i = 1, n do r[i] = zero end
    return r
end

-- Every Kotlin array kind is the SAME runtime shape as a list in lua, so the whole
-- to<Kind>Array family is toList's copy. `asList` may alias rather than copy — that IS Kotlin's
-- view semantics for it. All of them were absent from every registry and emitted verbatim
-- (`xs:toIntArray()` — a nil method) right beside `toList`, which was registered and correct.
ktox_toTypedArray = ktox_toList
ktox_toIntArray = ktox_toList
ktox_toLongArray = ktox_toList
ktox_toShortArray = ktox_toList
ktox_toByteArray = ktox_toList
ktox_toFloatArray = ktox_toList
ktox_toDoubleArray = ktox_toList
ktox_toBooleanArray = ktox_toList

function ktox_asList(t)
    return t
end

-- ktox_iter: the stateless-for iterator a `for (x in <range>)` loop uses when the range may be a lazy
-- SEQUENCE rather than a list.
--
-- A sequence is an object whose ARRAY part is EMPTY, so `ipairs(seq)` yielded nothing and the loop body never ran — no
-- error, no output. Dispatching on the value's own shape also covers a receiver the type oracle cannot classify.
function ktox_iter(t)
    local i = 0
    -- A program's own Iterable or Sequence (its class answers `iterator()`) is walked through that iterator, and an
    -- Iterator is walked itself; a list is its array. A list holds no named key, so neither question costs it a call.
    local walk = t
    if type(t.iterator) == "function" then walk = t:iterator() end
    if type(walk.hasNext) == "function" then
        return function()
            if not walk:hasNext() then return nil end
            i = i + 1
            return i, walk:next()
        end
    end
    return function()
        i = i + 1
        local v = t[i]
        if v == nil then return nil end
        return i, unbox(v)
    end
end

-- concatLists: builds one list from several, in order. Backs the `*spread` argument forms of the list
-- factories — `listOf(a, *arr, b)` — which a lua table constructor cannot splice.
function ktox_concatLists(...)
    local r, n = {}, 0
    local count = select("#", ...)
    for i = 1, count do
        local part = select(i, ...)
        for k = 1, #part do n = n + 1; r[n] = part[k] end
    end
    return r
end

-- spreadArgs: the argument list of a call with a `*spread` in it - each plain argument in its own one-element table
-- and each spread as the table it is, concatenated and unpacked. A call cannot splice a table into its arguments,
-- and an `unpack` anywhere but last is cut to one value.
--
-- A null is an argument like any other. A plain one comes as ktox_varargs' one-element table holding the sentinel
-- (`{nil}` is empty, and dropped the argument), a spread array holds it as the sentinel, and each goes to the callee
-- as the nil it is - every slot unpacked, a trailing nil included, so a vararg counts it and a parameter reads it.
local ktox_args_unpack = table.unpack or unpack
function ktox_spreadArgs(...)
    local r, n = {}, 0
    for i = 1, select("#", ...) do
        local part = select(i, ...)
        for k = 1, #part do
            n = n + 1
            r[n] = unbox(part[k])
        end
    end
    return ktox_args_unpack(r, 1, n)
end

-- -------------------------------------------------------------------------
-- In-place list mutators
--
-- Kotlin's mutating sort twins (sortBy/sortWith/sortDescending/reverse/shuffle) were BUILD
-- REJECTIONS while their copying versions were all lowered and stable — so `list.sortBy { … }`
-- failed the build with everything it needed already present. Each of these delegates to the
-- COPYING helper and writes the result back, so #145's stability is inherited by construction
-- (ktox_stable_sorted stays the only sort entry point in the runtime).
-- -------------------------------------------------------------------------

local function _writeBack(t, sorted)
    for i = 1, #sorted do t[i] = sorted[i] end
    return nil
end

function ktox_sort(t) return _writeBack(t, ktox_sorted(t)) end

function ktox_sortDescending(t) return _writeBack(t, ktox_sortedDescending(t)) end

function ktox_sortBy(t, fn) return _writeBack(t, ktox_sortedBy(t, fn)) end

function ktox_sortByDescending(t, fn) return _writeBack(t, ktox_sortedByDescending(t, fn)) end

function ktox_sortWith(t, cmp) return _writeBack(t, ktox_sortedWith(t, cmp)) end

-- reverse: in place, unlike ktox_reversed's copy.
function ktox_reverse(t)
    local n = #t
    for i = 1, math.floor(n / 2) do
        t[i], t[n - i + 1] = t[n - i + 1], t[i]
    end
end

function ktox_shuffle(t)
    return _writeBack(t, ktox_shuffled(t))
end

-- fill: overwrite every slot with v (Unit in Kotlin) - or, on an array, the slots from `from` (0-based) up to `to`
-- (exclusive), as `Array.fill(element, fromIndex, toIndex)` takes them. The range was read as no range at all,
-- and `ints.fill(7, 1, 2)` wrote every slot.
function ktox_fill(t, v, from, to)
    local bv = box(v)
    local first = (from or 0) + 1
    local last = to or #t
    if first < 1 or last > #t or first > last + 1 then
        ktox_throw("IndexOutOfBoundsException", "fromIndex: " .. tostring(from) .. ", toIndex: " .. tostring(to) .. ", size: " .. tostring(#t))
    end
    for i = first, last do t[i] = bv end
end

-- set: Kotlin's `MutableList.set(i, v)` answers the PREVIOUS element, and takes a 0-based index.
function ktox_set(t, i, v)
    if i < 0 or i >= #t then
        ktox_throw("IndexOutOfBoundsException", "Index " .. tostring(i) .. " out of bounds for length " .. tostring(#t))
    end
    local old = t[i + 1]
    t[i + 1] = box(v)
    return unbox(old)
end

-- removeAll / retainAll: BOTH overloads. The second argument is either a PREDICATE or a COLLECTION,
-- distinguished by its lua type. A compacting write-index loop keeps the identity of the table, which
-- a filter-and-rebind cannot — the caller holds the same list.
local function _compactInPlace(t, keep)
    local w = 0
    local n = #t
    for r = 1, n do
        if keep(t[r]) then w = w + 1; t[w] = t[r] end
    end
    for i = n, w + 1, -1 do t[i] = nil end
    return w ~= n
end

function ktox_removeAll(t, predOrColl, eq)
    if type(predOrColl) == "function" then
        return _compactInPlace(t, function(v) return not predOrColl(v) end)
    end
    if eq ~= nil then
        return _compactInPlace(t, function(v) return not ktox_hasBy(predOrColl, v, eq) end)
    end
    return _compactInPlace(t, function(v) return not ktox_contains(predOrColl, v) end)
end

function ktox_retainAll(t, predOrColl, eq)
    if type(predOrColl) == "function" then
        return _compactInPlace(t, predOrColl)
    end
    if eq ~= nil then
        return _compactInPlace(t, function(v) return ktox_hasBy(predOrColl, v, eq) end)
    end
    return _compactInPlace(t, function(v) return ktox_contains(predOrColl, v) end)
end

function ktox_removeIf(t, pred)
    return _compactInPlace(t, function(v) return not pred(v) end)
end

-- replaceAll: rewrite each element through fn, in place (Unit in Kotlin).
function ktox_replaceAll(t, fn)
    for i = 1, #t do t[i] = box(fn(unbox(t[i]))) end
end

function ktox_addFirst(t, v)
    table.insert(t, 1, box(v))
end

function ktox_addLast(t, v)
    t[#t + 1] = box(v)
end

-- swap: Kotlin's Collections.swap — both indices are 0-based.
function ktox_swap(t, i, j)
    t[i + 1], t[j + 1] = t[j + 1], t[i + 1]
end

-- joinToString: Kotlin's FULL signature —
--   joinToString(separator = ", ", prefix = "", postfix = "", limit = -1, truncated = "...", transform = null)
--
-- Every slot is filled by the EMITTER from the resolved argument, so a named-only call site is
-- correct. Before this the helper took (t, separator, fn), so `joinToString(", ", "[", "]")` handed
-- the prefix to the transform slot (attempt to call a string), `joinToString { it }` handed the
-- lambda to the separator slot, and `joinToString(limit = 2)` concatenated with the SEPARATOR "2".
function ktox_joinToString(t, separator, prefix, postfix, limit, truncated, transform)
    if separator == nil then separator = ", " end
    if prefix == nil then prefix = "" end
    if postfix == nil then postfix = "" end
    if limit == nil then limit = -1 end
    if truncated == nil then truncated = "..." end
    local n = #t
    local count = n
    if limit >= 0 and limit < count then count = limit end
    local parts = {}
    for i = 1, count do
        local v = unbox(t[i])
        if transform ~= nil then v = transform(v) end
        parts[i] = ktox_tostring(v)
    end
    local body = table.concat(parts, separator)
    if limit >= 0 and n > limit then
        body = body .. ((count > 0) and separator or "") .. truncated
    end
    return prefix .. body .. postfix
end

-- joinTo: appends joined elements to a buffer (list of strings) and returns it.
function ktox_joinTo(t, buffer, separator, fn)
    if separator == nil then separator = ", " end
    local n = #t
    for i = 1, n do
        local v = unbox(t[i])
        if fn ~= nil then v = fn(v) end
        local s = ktox_tostring(v)
        buffer[#buffer + 1] = s
        if i < n then buffer[#buffer + 1] = separator end
    end
    return buffer
end

-- -------------------------------------------------------------------------
-- Additional element access
-- -------------------------------------------------------------------------

-- findLast: returns the last element where fn(value) is truthy, or nil.
function ktox_findLast(t, fn)
    for i = #t, 1, -1 do
        if fn(unbox(t[i])) then return unbox(t[i]) end
    end
    return nil
end

-- firstNotNullOf: returns fn(element) for the first element where the result is not nil.
-- Throws an error if no such element exists.
function ktox_firstNotNullOf(t, fn)
    for i = 1, #t do
        local v = fn(unbox(t[i]))
        if v ~= nil then return v end
    end
    ktox_throw("NoSuchElementException", "No element of the collection was transformed to a non-null value.")
end

-- firstNotNullOfOrNull: like firstNotNullOf but returns nil instead of throwing.
function ktox_firstNotNullOfOrNull(t, fn)
    for i = 1, #t do
        local v = fn(unbox(t[i]))
        if v ~= nil then return v end
    end
    return nil
end

-- foldRight / reduceRight: right-to-left, and the lambda takes the ELEMENT first.
--
-- Kotlin's right folds put the element ahead of the accumulator, the mirror of the left ones. Absent
-- from the routing surface, `list.foldRight(...)` emitted a colon call on a plain table and was a nil
-- method; JS reached Array.prototype.reduceRight, which binds (acc, element) — every parameter to
-- the wrong value, and the arithmetic ran clean on it.
function ktox_foldRight(t, initial, fn)
    local acc = initial
    for i = #t, 1, -1 do acc = fn(unbox(t[i]), acc) end
    return acc
end

function ktox_foldRightIndexed(t, initial, fn)
    local acc = initial
    for i = #t, 1, -1 do acc = fn(i - 1, unbox(t[i]), acc) end
    return acc
end

function ktox_reduceRight(t, fn)
    local n = #t
    if n == 0 then
        ktox_throw("UnsupportedOperationException", "Empty collection can't be reduced.")
    end
    local acc = t[n]
    for i = n - 1, 1, -1 do acc = fn(unbox(t[i]), acc) end
    return acc
end

function ktox_reduceRightOrNull(t, fn)
    if #t == 0 then return nil end
    return ktox_reduceRight(t, fn)
end

function ktox_reduceRightIndexed(t, fn)
    local n = #t
    if n == 0 then
        ktox_throw("UnsupportedOperationException", "Empty collection can't be reduced.")
    end
    local acc = t[n]
    for i = n - 1, 1, -1 do acc = fn(i - 1, unbox(t[i]), acc) end
    return acc
end

function ktox_reduceRightIndexedOrNull(t, fn)
    if #t == 0 then return nil end
    return ktox_reduceRightIndexed(t, fn)
end

-- random / randomOrNull: one element, uniformly. Kotlin throws on an empty collection.
function ktox_random(t)
    local n = #t
    if n == 0 then
        ktox_throw("NoSuchElementException", "Collection is empty.")
    end
    return unbox(t[ktox_randint(n)])
end

function ktox_randomOrNull(t)
    local n = #t
    if n == 0 then return nil end
    return unbox(t[ktox_randint(n)])
end

-- single: returns the single element (or single element matching fn), throws if not exactly one.
function ktox_single(t, fn)
    if fn then
        local found = nil
        for i = 1, #t do
            if fn(unbox(t[i])) then
                if found ~= nil then ktox_throw("IllegalArgumentException", "Collection contains more than one matching element.") end
                found = t[i]
            end
        end
        if found == nil then ktox_throw("NoSuchElementException", "Collection contains no element matching the predicate.") end
        return unbox(found)
    else
        if #t ~= 1 then ktox_throw(#t == 0 and "NoSuchElementException" or "IllegalArgumentException",
            #t == 0 and "Collection is empty." or "Collection has more than one element.") end
        return unbox(t[1])
    end
end

-- singleOrNull: like single but returns nil instead of throwing.
function ktox_singleOrNull(t, fn)
    if fn then
        local found = nil
        for i = 1, #t do
            if fn(unbox(t[i])) then
                if found ~= nil then return nil end
                found = t[i]
            end
        end
        return unbox(found)
    else
        if #t ~= 1 then return nil end
        return unbox(t[1])
    end
end

-- elementAt: returns the element at the given 0-based index (Kotlin-style).
function ktox_elementAt(t, index)
    local v = t[index + 1]
    if v == nil then ktox_throw("IndexOutOfBoundsException", "Index out of bounds: " .. tostring(index)) end
    return unbox(v)
end

-- elementAtOrElse: returns the element at 0-based index, or defaultFn(index) if out of bounds.
function ktox_elementAtOrElse(t, index, defaultFn)
    local v = t[index + 1]
    if v == nil then return defaultFn(index) end
    return unbox(v)
end

-- elementAtOrNull: returns the element at 0-based index, or nil if out of bounds.
function ktox_elementAtOrNull(t, index)
    return unbox(t[index + 1])
end

-- binarySearch over a sorted list: the key's index, else -(insertion point) - 1, as Kotlin answers. The key may be a
-- comparison function instead (Kotlin's `binarySearch { it.compareTo(x) }`); fromIndex / toIndex bound the search.
function ktox_binarySearch(t, key, fromIndex, toIndex)
    local compare
    if type(key) == "function" then
        compare = key
        key, fromIndex, toIndex = nil, fromIndex, toIndex
    end
    local lo = fromIndex or 0
    local hi = (toIndex or #t) - 1
    while lo <= hi do
        local mid = math.floor((lo + hi) / 2)
        local v = unbox(t[mid + 1])
        local c
        if compare ~= nil then c = compare(v) elseif v < key then c = -1 elseif v > key then c = 1 else c = 0 end
        if c < 0 then lo = mid + 1 elseif c > 0 then hi = mid - 1 else return mid end
    end
    return -(lo + 1)
end

-- getOrNull: returns the element at 0-based index, or nil if out of bounds.
function ktox_getOrNull(t, index)
    return unbox(t[index + 1])
end

-- indexOfFirst: returns the 0-based index of the first element matching fn, or -1.
function ktox_indexOfFirst(t, fn)
    for i = 1, #t do
        if fn(unbox(t[i])) then return i - 1 end
    end
    return -1
end

-- indexOfLast: returns the 0-based index of the last element matching fn, or -1.
function ktox_indexOfLast(t, fn)
    for i = #t, 1, -1 do
        if fn(unbox(t[i])) then return i - 1 end
    end
    return -1
end

-- -------------------------------------------------------------------------
-- Additional filtering
-- -------------------------------------------------------------------------

-- filterNot: returns elements where fn(value) is falsy.
function ktox_filterNot(t, fn)
    local r, n = {}, 0
    for i = 1, #t do
        if not fn(unbox(t[i])) then n = n + 1; r[n] = t[i] end
    end
    return r
end

-- The whole set a string `cls` may name — lua's own type() answers.
local _KTOX_RUNTIME_KINDS = {
    string = true, number = true, boolean = true, int = true, list = true, map = true, set = true, pair = true, triple = true,
    collection = true,
}

-- The per-element `is T` test filterIsInstance needs, where `cls` is either a CLASS RECORD (a class or
-- interface table — ktox_isinstance's contract) or a runtime KIND, for a T whose values are not tables
-- at all. Shared by the eager and lazy filterIsInstance/filterIsInstanceTo; the sequence forms used
-- metatable IDENTITY, which can match neither a String nor a subclass.
--
-- The emitter used to thread the reified type argument's SOURCE TEXT here, and an unrecognized name
-- fell back to matching the instance's own registered class name — a SUBTYPE question answered by name
-- equality, so a subclass never matched its supertype, an interface never matched its implementor, and
-- an extern type (registering no name at all) matched nothing whatsoever. Every unit in a consumer's
-- battle reported zero moves for a play session, silently (KTOX-ISSUES #237). A check that CANNOT be
-- honoured must not answer false, so both unanswerable shapes throw.
function ktox_isinstance_of(v, cls, ...)
    if cls == nil then
        ktox_throw(
            "IllegalArgumentException",
            "ktox_filterIsInstance: the classifier is nil — no class of that name exists in this VM, " ..
                "so the instance check cannot be honoured"
        )
    end
    if type(cls) ~= "string" then return ktox_isinstance(v, cls, ...) end
    if not _KTOX_RUNTIME_KINDS[cls] then
        ktox_throw(
            "IllegalArgumentException",
            "ktox_filterIsInstance: `" .. cls .. "` is not a runtime kind — a class classifier must " ..
                "arrive as its TABLE, not its name"
        )
    end
    return ktox_isKind(v, cls)
end

-- filterIsInstance: returns the elements `is cls` accepts (see ktox_isinstance_of).
function ktox_filterIsInstance(t, cls, ...)
    local r, n = {}, 0
    for i = 1, #t do
        local v = t[i]
        if ktox_isinstance_of(v, cls, ...) then n = n + 1; r[n] = v end
    end
    return r
end

-- `list.iterator()`: Kotlin's Iterator over a list - hasNext and next, which the lowering of a `for` over a
-- program's own iterator spells out, and which a program's `operator fun iterator()` answers with. A set is the
-- same array. `remove` (a MutableIterator's) takes the element `next` last answered out of the array the program
-- holds; a map's iterator (ktox_mapIterator) walks a snapshot of its entries and removes by key from the map.
local KtoxIterator = {}
KtoxIterator.__index = KtoxIterator

function KtoxIterator:hasNext()
    return self.__i < #self.__t
end

function KtoxIterator:next()
    if self.__i >= #self.__t then ktox_throw("NoSuchElementException", "the iterator has no next element") end
    self.__i = self.__i + 1
    self.__last = self.__i
    return unbox(self.__t[self.__i])
end

function KtoxIterator:remove()
    local last = self.__last
    if last == nil then ktox_throw("IllegalStateException", "remove() needs a next() before it") end
    self.__last = nil
    local removed = table.remove(self.__t, last)
    self.__i = last - 1
    if self.__map ~= nil then ktox_removeKey(self.__map, removed.key) end
end


-- An Iterable the standard library reads as a list (core's EITHER_COLLECTION_VALUE): a list or a set table is one
-- already; any other - a program's own Iterable class, a sequence's asIterable() - is walked through its iterator.
function ktox_iterableAsList(t)
    if type(t) ~= "table" or type(t.iterator) ~= "function" then return t end
    local r, n = {}, 0
    for _, v in ktox_iter(t) do
        n = n + 1
        r[n] = box(v)
    end
    return r
end

function ktox_iterator(t)
    -- A program's own Iterable or Sequence answers its own iterator; a list one over its array.
    if type(t.iterator) == "function" then return t:iterator() end
    return setmetatable({__t = t, __i = 0}, KtoxIterator)
end

-- `sequence { }` / `iterator { }`: the builder's block runs in a coroutine, a step to each value its walk asks for, so
-- `sequence { while (true) yield(x) }.take(3)` runs three steps. A yield anywhere in the block suspends it - lua's
-- coroutines are the call stack's own. Values travel boxed, as a list's do, so a null element is one.
local function _ktox_builderStep(co)
    if coroutine.status(co) == "dead" then return nil end
    local ok, v = coroutine.resume(co)
    if not ok then error(v, 0) end
    if coroutine.status(co) == "dead" then return nil end
    return v
end

-- A sequence the runtime makes itself - a builder's: what the runtime library asks of every sequence is its iterator(),
-- and this one answers a fresh one from `factory` each walk, as Kotlin's does.
local KtoxNativeSequence = {}
KtoxNativeSequence.__index = KtoxNativeSequence
KtoxNativeSequence.__ktox_class_name = "Sequence"
KtoxNativeSequence.__ktox_interfaces = { "kotlin.sequences.Sequence" }

function KtoxNativeSequence:iterator()
    return self.__factory()
end

function ktox_nativeSequence(factory)
    return setmetatable({__factory = factory}, KtoxNativeSequence)
end

local KtoxBuilderIterator = {}
KtoxBuilderIterator.__index = KtoxBuilderIterator
KtoxBuilderIterator.__ktox_interfaces = { "kotlin.collections.Iterator" }

function ktox_sequenceBuilder(block)
    return ktox_nativeSequence(function()
        return setmetatable({__co = coroutine.create(function() block(nil) end)}, KtoxBuilderIterator)
    end)
end

function ktox_iteratorBuilder(block)
    return setmetatable({__co = coroutine.create(function() block(nil) end)}, KtoxBuilderIterator)
end

function KtoxBuilderIterator:hasNext()
    if self.__ahead == nil then self.__ahead = _ktox_builderStep(self.__co) end
    return self.__ahead ~= nil
end

function KtoxBuilderIterator:next()
    if not self:hasNext() then ktox_throw("NoSuchElementException", "the iterator has no next element") end
    local v = self.__ahead
    self.__ahead = nil
    return unbox(v)
end


-- A builder's yield: the value, boxed, out of the coroutine running the block.
function ktox_yield(v)
    coroutine.yield(box(v))
end

-- And yieldAll: each value of a list, a sequence or an iterator, in turn. A sequence - the runtime library's, a builder's,
-- a program's own - and an Iterable object are walked through the iterator they answer.
function ktox_yieldAll(xs)
    if type(xs) == "table" and type(xs.iterator) == "function" then xs = xs:iterator() end
    if type(xs) == "table" and type(xs.hasNext) == "function" then
        while xs:hasNext() do coroutine.yield(box(xs:next())) end
        return
    end
    for i = 1, #xs do coroutine.yield(xs[i]) end
end

-- `list.listIterator(index)`: Kotlin's ListIterator over a list - Java's cursor BETWEEN elements (`__i` elements lie
-- before it), walked both ways, its next and previous indices, and the changes made through it: `set` replaces what
-- next or previous last answered (`__last`, 1-based), `add` inserts at the cursor and steps past it, `remove` takes
-- out what was last answered.
local KtoxListIterator = {}
KtoxListIterator.__index = KtoxListIterator

function ktox_listIterator(t, index)
    index = index or 0
    if index < 0 or index > #t then
        ktox_throw("IndexOutOfBoundsException", "Index: " .. tostring(index) .. ", Size: " .. tostring(#t))
    end
    return setmetatable({__t = t, __i = index}, KtoxListIterator)
end

function KtoxListIterator:hasNext()
    return self.__i < #self.__t
end

function KtoxListIterator:hasPrevious()
    return self.__i > 0
end

function KtoxListIterator:nextIndex()
    return self.__i
end

function KtoxListIterator:previousIndex()
    return self.__i - 1
end

function KtoxListIterator:next()
    if self.__i >= #self.__t then ktox_throw("NoSuchElementException", "the iterator has no next element") end
    self.__i = self.__i + 1
    self.__last = self.__i
    return unbox(self.__t[self.__i])
end

function KtoxListIterator:previous()
    if self.__i <= 0 then ktox_throw("NoSuchElementException", "the iterator has no previous element") end
    self.__last = self.__i
    self.__i = self.__i - 1
    return unbox(self.__t[self.__last])
end

function KtoxListIterator:set(v)
    if self.__last == nil then ktox_throw("IllegalStateException", "set() needs a next() or a previous() before it") end
    self.__t[self.__last] = box(v)
end

function KtoxListIterator:add(v)
    table.insert(self.__t, self.__i + 1, box(v))
    self.__i = self.__i + 1
    self.__last = nil
end

function KtoxListIterator:remove()
    local last = self.__last
    if last == nil then ktox_throw("IllegalStateException", "remove() needs a next() or a previous() before it") end
    table.remove(self.__t, last)
    if last <= self.__i then self.__i = self.__i - 1 end
    self.__last = nil
end

function ktox_mapIterator(m)
    return setmetatable({__t = ktox_entries(m), __i = 0, __map = m}, KtoxIterator)
end

-- filterTo: appends elements matching fn to dst and returns dst.
function ktox_filterTo(t, dst, fn)
    local n = #dst
    for i = 1, #t do
        if fn(unbox(t[i])) then n = n + 1; dst[n] = t[i] end
    end
    return dst
end

-- filterNotTo: appends elements not matching fn to dst and returns dst.
function ktox_filterNotTo(t, dst, fn)
    local n = #dst
    for i = 1, #t do
        if not fn(unbox(t[i])) then n = n + 1; dst[n] = t[i] end
    end
    return dst
end

-- filterNotNullTo: appends non-nil elements to dst and returns dst.
function ktox_filterNotNullTo(t, dst)
    local n = #dst
    for i = 1, #t do
        if t[i] ~= nil then n = n + 1; dst[n] = t[i] end
    end
    return dst
end

-- filterIndexedTo: appends elements matching fn(index, value) to dst and returns dst.
function ktox_filterIndexedTo(t, dst, fn)
    local n = #dst
    for i = 1, #t do
        if fn(i - 1, unbox(t[i])) then n = n + 1; dst[n] = t[i] end
    end
    return dst
end

-- filterIsInstanceTo: appends elements that are instances of cls to dst and returns dst.
--
-- Its reified R is inferred from the DESTINATION (`filterIsInstanceTo(mutableListOf<Move>())`), so the
-- classifier was missing from every call site — and the `cls == nil` arm below copied EVERYTHING, the
-- exact silent-wrong #237 is about. The shared test decides, kinds included.
--
-- A SET destination holds what it holds once (ktox_addUnique, which also keeps a sorted one sorted); appending to it
-- held an element twice that the set already had.
function ktox_filterIsInstanceTo(t, dst, cls, ...)
    if _ktox_sets[dst] then
        for i = 1, #t do
            if ktox_isinstance_of(t[i], cls, ...) then ktox_addUnique(dst, unbox(t[i])) end
        end
        return dst
    end
    local n = #dst
    for i = 1, #t do
        if ktox_isinstance_of(t[i], cls, ...) then n = n + 1; dst[n] = t[i] end
    end
    return dst
end

-- -------------------------------------------------------------------------
-- Additional transformations
-- -------------------------------------------------------------------------

-- mapTo: applies fn to each element, appending results to dst, and returns dst.
function ktox_mapTo(t, dst, fn)
    local n = #dst
    for i = 1, #t do n = n + 1; dst[n] = box(fn(unbox(t[i]))) end
    return dst
end

-- mapIndexedTo: like mapIndexed, appending results to dst, and returns dst.
function ktox_mapIndexedTo(t, dst, fn)
    local n = #dst
    for i = 1, #t do n = n + 1; dst[n] = box(fn(i - 1, unbox(t[i]))) end
    return dst
end

-- mapNotNullTo: like mapNotNull, appending non-nil results to dst, and returns dst.
function ktox_mapNotNullTo(t, dst, fn)
    local n = #dst
    for i = 1, #t do
        local v = fn(unbox(t[i]))
        if v ~= nil then n = n + 1; dst[n] = v end
    end
    return dst
end

-- mapIndexedNotNull: maps with index and removes nil results.
function ktox_mapIndexedNotNull(t, fn)
    local r, n = {}, 0
    for i = 1, #t do
        local v = fn(i - 1, unbox(t[i]))
        if v ~= nil then n = n + 1; r[n] = v end
    end
    return r
end

-- mapIndexedNotNullTo: like mapIndexedNotNull, appending to dst, and returns dst.
function ktox_mapIndexedNotNullTo(t, dst, fn)
    local n = #dst
    for i = 1, #t do
        local v = fn(i - 1, unbox(t[i]))
        if v ~= nil then n = n + 1; dst[n] = v end
    end
    return dst
end

-- flatMapTo: appends flatMapped elements to dst and returns dst.
function ktox_flatMapTo(t, dst, fn)
    local n = #dst
    for i = 1, #t do
        local sub = fn(unbox(t[i]))
        for j = 1, #sub do n = n + 1; dst[n] = sub[j] end
    end
    return dst
end

-- flatMapIndexed: flatMap with the KOTLIN 0-based index argument (#93).
function ktox_flatMapIndexed(t, fn)
    local r, n = {}, 0
    for i = 1, #t do
        local sub = fn(i - 1, unbox(t[i]))
        for j = 1, #sub do n = n + 1; r[n] = sub[j] end
    end
    return r
end

-- flatMapIndexedTo: appends flatMapIndexed elements to dst and returns dst.
function ktox_flatMapIndexedTo(t, dst, fn)
    local n = #dst
    for i = 1, #t do
        local sub = fn(i - 1, unbox(t[i]))
        for j = 1, #sub do n = n + 1; dst[n] = sub[j] end
    end
    return dst
end

-- -------------------------------------------------------------------------
-- Additional folding / scanning
-- -------------------------------------------------------------------------

-- foldIndexed: fold with the KOTLIN 0-based index passed as first lambda argument (#93).
function ktox_foldIndexed(t, init, fn)
    local acc = init
    for i = 1, #t do acc = fn(i - 1, acc, unbox(t[i])) end
    return acc
end

-- reduceOrNull: like reduce but returns nil for an empty collection.
function ktox_reduceOrNull(t, fn)
    if #t == 0 then return nil end
    local acc = t[1]
    for i = 2, #t do acc = fn(acc, unbox(t[i])) end
    return acc
end

-- reduceIndexed: reduce with the KOTLIN 0-based index passed as first lambda argument (#93).
function ktox_reduceIndexed(t, fn)
    local n = #t
    if n == 0 then ktox_throw("UnsupportedOperationException", "Empty collection can't be reduced.") end
    local acc = t[1]
    for i = 2, n do acc = fn(i - 1, acc, unbox(t[i])) end
    return acc
end

-- reduceIndexedOrNull: like reduceIndexed but returns nil for an empty collection.
function ktox_reduceIndexedOrNull(t, fn)
    if #t == 0 then return nil end
    local acc = t[1]
    for i = 2, #t do acc = fn(i - 1, acc, unbox(t[i])) end
    return acc
end

-- runningFold: returns a list of all intermediate accumulator values, starting with init.
function ktox_runningFold(t, init, fn)
    local r = {init}
    local acc = init
    for i = 1, #t do acc = fn(acc, unbox(t[i])); r[i + 1] = box(acc) end
    return r
end

-- runningFoldIndexed: runningFold with the KOTLIN 0-based index passed first (#93).
function ktox_runningFoldIndexed(t, init, fn)
    local r = {init}
    local acc = init
    for i = 1, #t do acc = fn(i - 1, acc, unbox(t[i])); r[i + 1] = box(acc) end
    return r
end

-- runningReduce: like runningFold but uses the first element as the initial value.
function ktox_runningReduce(t, fn)
    if #t == 0 then return {} end
    local r = {t[1]}
    local acc = t[1]
    for i = 2, #t do acc = fn(acc, unbox(t[i])); r[i] = box(acc) end
    return r
end

-- runningReduceIndexed: runningReduce with KOTLIN's 0-based index as the first lambda argument
-- (#93) — matching ktox_runningFoldIndexed / ktox_reduceIndexed. It used to pass lua's 1-based `i`,
-- so `runningReduceIndexed { i, a, b -> i * 100 + a + b }` answered [3, 204, 506] where Kotlin
-- answers [3, 104, 306]: arithmetic that runs clean on the wrong numbers.
function ktox_runningReduceIndexed(t, fn)
    if #t == 0 then return {} end
    local r = {t[1]}
    local acc = t[1]
    for i = 2, #t do acc = fn(i - 1, acc, unbox(t[i])); r[i] = box(acc) end
    return r
end

-- scan: alias for runningFold (Kotlin 1.4+).
ktox_scan = ktox_runningFold

-- scanIndexed: alias for runningFoldIndexed (Kotlin 1.4+).
ktox_scanIndexed = ktox_runningFoldIndexed

-- -------------------------------------------------------------------------
-- Aggregation
-- -------------------------------------------------------------------------

-- average: returns the arithmetic mean of a numeric sequence, or NaN if empty.
-- Kotlin's average() of an empty collection is Double.NaN, NOT null. A nil either dies in
-- arithmetic far from the cause or short-circuits an elvis into a wrong default; NaN compares false
-- against everything exactly as Kotlin's does.
function ktox_average(t)
    local n = #t
    if n == 0 then return 0 / 0 end
    local s = 0
    for i = 1, n do s = s + t[i] end
    return s / n
end

-- sumBy: sum of Integer-valued fn(element) (deprecated in Kotlin, equivalent to sumOf).
function ktox_sumBy(t, fn)
    local s = 0
    for i = 1, #t do s = s + fn(unbox(t[i])) end
    return s
end

-- sumByDouble: sum of Double-valued fn(element) (deprecated in Kotlin, equivalent to sumOf).
function ktox_sumByDouble(t, fn)
    local s = 0.0
    for i = 1, #t do s = s + fn(unbox(t[i])) end
    return s
end

-- max, min, maxBy, minBy: Kotlin's (since 1.7), which THROW NoSuchElementException on an empty collection where
-- their OrNull forms answer null. They answered nil, the meaning they had before Kotlin 1.4 deprecated it, and the
-- member read that followed was "attempt to index a nil value" far from the empty list.
function ktox_max(t)
    if #t == 0 then ktox_throw("NoSuchElementException", "Collection is empty.") end
    return ktox_maxOrNull(t)
end

function ktox_min(t)
    if #t == 0 then ktox_throw("NoSuchElementException", "Collection is empty.") end
    return ktox_minOrNull(t)
end

function ktox_maxBy(t, fn)
    if #t == 0 then ktox_throw("NoSuchElementException", "Collection is empty.") end
    return ktox_maxByOrNull(t, fn)
end

function ktox_minBy(t, fn)
    if #t == 0 then ktox_throw("NoSuchElementException", "Collection is empty.") end
    return ktox_minByOrNull(t, fn)
end

-- maxOf: returns the maximum value of fn(element), throws if empty.
function ktox_maxOf(t, fn)
    local n = #t
    if n == 0 then ktox_throw("NoSuchElementException", "Collection is empty.") end
    local m = fn(unbox(t[1]))
    for i = 2, n do local v = fn(unbox(t[i])); if _ktox_less(m, v) then m = v end end
    return m
end

-- maxOfOrNull: returns the maximum value of fn(element), or nil if empty.
function ktox_maxOfOrNull(t, fn)
    local n = #t
    if n == 0 then return nil end
    local m = fn(unbox(t[1]))
    for i = 2, n do local v = fn(unbox(t[i])); if _ktox_less(m, v) then m = v end end
    return m
end

-- minOf: returns the minimum value of fn(element), throws if empty.
function ktox_minOf(t, fn)
    local n = #t
    if n == 0 then ktox_throw("NoSuchElementException", "Collection is empty.") end
    local m = fn(unbox(t[1]))
    for i = 2, n do local v = fn(unbox(t[i])); if _ktox_less(v, m) then m = v end end
    return m
end

-- minOfOrNull: returns the minimum value of fn(element), or nil if empty.
function ktox_minOfOrNull(t, fn)
    local n = #t
    if n == 0 then return nil end
    local m = fn(unbox(t[1]))
    for i = 2, n do local v = fn(unbox(t[i])); if _ktox_less(v, m) then m = v end end
    return m
end

-- maxWith: returns the element with the largest value according to comparator cmp, throws if empty.
-- cmp(a, b) returns negative when a < b, 0 when equal, positive when a > b.
function ktox_maxWith(t, cmp)
    local n = #t
    if n == 0 then ktox_throw("NoSuchElementException", "Collection is empty.") end
    local m = unbox(t[1])
    for i = 2, n do local v = unbox(t[i]); if cmp(m, v) < 0 then m = v end end
    return m
end

-- maxWithOrNull: like maxWith but returns nil if empty.
function ktox_maxWithOrNull(t, cmp)
    local n = #t
    if n == 0 then return nil end
    local m = unbox(t[1])
    for i = 2, n do local v = unbox(t[i]); if cmp(m, v) < 0 then m = v end end
    return m
end

-- minWith: returns the element with the smallest value according to comparator cmp, throws if empty.
function ktox_minWith(t, cmp)
    local n = #t
    if n == 0 then ktox_throw("NoSuchElementException", "Collection is empty.") end
    local m = unbox(t[1])
    for i = 2, n do local v = unbox(t[i]); if cmp(m, v) > 0 then m = v end end
    return m
end

-- minWithOrNull: like minWith but returns nil if empty.
function ktox_minWithOrNull(t, cmp)
    local n = #t
    if n == 0 then return nil end
    local m = unbox(t[1])
    for i = 2, n do local v = unbox(t[i]); if cmp(m, v) > 0 then m = v end end
    return m
end

-- maxOfWith: returns the maximum value of fn(element) using comparator cmp, throws if empty.
function ktox_maxOfWith(t, cmp, fn)
    local n = #t
    if n == 0 then ktox_throw("NoSuchElementException", "Collection is empty.") end
    local m = fn(unbox(t[1]))
    for i = 2, n do local v = fn(unbox(t[i])); if cmp(m, v) < 0 then m = v end end
    return m
end

-- maxOfWithOrNull: like maxOfWith but returns nil if empty.
function ktox_maxOfWithOrNull(t, cmp, fn)
    local n = #t
    if n == 0 then return nil end
    local m = fn(unbox(t[1]))
    for i = 2, n do local v = fn(unbox(t[i])); if cmp(m, v) < 0 then m = v end end
    return m
end

-- minOfWith: returns the minimum value of fn(element) using comparator cmp, throws if empty.
function ktox_minOfWith(t, cmp, fn)
    local n = #t
    if n == 0 then ktox_throw("NoSuchElementException", "Collection is empty.") end
    local m = fn(unbox(t[1]))
    for i = 2, n do local v = fn(unbox(t[i])); if cmp(m, v) > 0 then m = v end end
    return m
end

-- minOfWithOrNull: like minOfWith but returns nil if empty.
function ktox_minOfWithOrNull(t, cmp, fn)
    local n = #t
    if n == 0 then return nil end
    local m = fn(unbox(t[1]))
    for i = 2, n do local v = fn(unbox(t[i])); if cmp(m, v) > 0 then m = v end end
    return m
end

-- -------------------------------------------------------------------------
-- Additional ordering / deduplication
-- -------------------------------------------------------------------------

-- sorted: returns a sorted copy of the sequence using natural (ascending) ordering.
-- Natural order goes through ktox_compare, so a user `Comparable` sorts by its own compareTo
-- instead of raising "attempt to compare __lt on table and table".
function ktox_sorted(t)
    return ktox_stable_sorted(t, function(a, b) return ktox_compare(a, b) < 0 end)
end

-- sortedDescending: returns a sorted copy in descending natural ordering.
function ktox_sortedDescending(t)
    return ktox_stable_sorted(t, function(a, b) return ktox_compare(a, b) > 0 end)
end

-- sortedArray / sortedArrayDescending: the ARRAY spellings of sorted()/sortedDescending(). Both
-- answer a new array in Kotlin, so they are the same copy-and-sort.
ktox_sortedArray = ktox_sorted
ktox_sortedArrayDescending = ktox_sortedDescending

-- sortedWith: returns a sorted copy using the given comparator.
-- cmp(a, b) returns negative when a < b, 0 when equal, positive when a > b.
function ktox_sortedWith(t, cmp)
    return ktox_stable_sorted(t, function(a, b) return cmp(a, b) < 0 end)
end

-- -------------------------------------------------------------------------
-- kotlin.comparisons — the comparator FACTORIES
--
-- `xs.sortedWith(compareBy { it.n })` is the only idiomatic way to build a Comparator, and NOTHING
-- defined compareBy in either runtime: lua raised "attempt to call a nil value", JS a ReferenceError.
-- sortedWith / minWith / maxWith were all lowered and all unreachable.
--
-- A comparator is a CALLABLE TABLE rather than a bare function, because Kotlin's `thenBy` is a
-- Comparator MEMBER — `compareBy { … }.thenBy { … }` emits a colon call on the produced value, so the
-- value has to carry the methods. `__call` keeps it usable everywhere a plain `cmp(a, b)` is expected.
-- -------------------------------------------------------------------------

local KtoxComparator = {}
KtoxComparator.__index = KtoxComparator
KtoxComparator.__call = function(self, a, b) return self.__cmp(a, b) end

local function _comparator(cmp)
    return setmetatable({__cmp = cmp}, KtoxComparator)
end

-- `Comparator { a, b -> }`, and an `object : Comparator<T> { compare }` core lowers to it: the comparator value.
function ktox_comparator(cmp)
    return _comparator(cmp)
end

-- Comparator.compare, called by name: what the comparator answers when it is called.
function KtoxComparator:compare(a, b)
    return self.__cmp(a, b)
end

function KtoxComparator:thenBy(selector)
    local first = self.__cmp
    return _comparator(function(a, b)
        local r = first(a, b)
        if r ~= 0 then return r end
        return ktox_compare(selector(a), selector(b))
    end)
end

function KtoxComparator:thenByDescending(selector)
    local first = self.__cmp
    return _comparator(function(a, b)
        local r = first(a, b)
        if r ~= 0 then return r end
        return -ktox_compare(selector(a), selector(b))
    end)
end

-- Comparator.then / thenComparator: chain on another comparator rather than a selector.
function KtoxComparator:thenComparator(other)
    local first = self.__cmp
    return _comparator(function(a, b)
        local r = first(a, b)
        if r ~= 0 then return r end
        return other(a, b)
    end)
end

function KtoxComparator:reversed()
    local first = self.__cmp
    return _comparator(function(a, b) return -first(a, b) end)
end

-- compareBy(selector…): folds several selectors LEFT TO RIGHT, which is Kotlin's contract for the
-- vararg overload.
function ktox_compareBy(...)
    local selectors = {...}
    local count = select("#", ...)
    return _comparator(function(a, b)
        for i = 1, count do
            local sel = selectors[i]
            local r = ktox_compare(sel(a), sel(b))
            if r ~= 0 then return r end
        end
        return 0
    end)
end

function ktox_compareByDescending(...)
    local ascending = ktox_compareBy(...)
    return _comparator(function(a, b) return -ascending(a, b) end)
end

function ktox_naturalOrder()
    return _comparator(ktox_compare)
end

function ktox_reverseOrder()
    return _comparator(function(a, b) return -ktox_compare(a, b) end)
end

-- maxOf / minOf over Comparables (a class with compareTo, a String): kotlin.comparisons', not kotlin.math's. Named apart
-- from the collection's ktox_maxOf(t, selector) above: a second ktox_maxOf replaced it, and every `xs.maxOf { }` compared
-- the list with its selector.
-- `maxOf(a, b, comparator)` / `minOf(a, b, comparator)`: the comparer first (core stamps which argument it is), then
-- the values, as many as the call gives. Named apart from the collection's ktox_maxOfWith(t, cmp, fn) above.
function ktox_maxOfValuesWith(cmp, ...)
    local best = select(1, ...)
    for i = 2, select("#", ...) do
        local v = select(i, ...)
        if cmp(v, best) > 0 then best = v end
    end
    return best
end

function ktox_minOfValuesWith(cmp, ...)
    local best = select(1, ...)
    for i = 2, select("#", ...) do
        local v = select(i, ...)
        if cmp(v, best) < 0 then best = v end
    end
    return best
end

function ktox_maxOfComparables(...)
    local best = select(1, ...)
    for i = 2, select("#", ...) do
        local v = select(i, ...)
        if ktox_compare(v, best) > 0 then best = v end
    end
    return best
end

function ktox_minOfComparables(...)
    local best = select(1, ...)
    for i = 2, select("#", ...) do
        local v = select(i, ...)
        if ktox_compare(v, best) < 0 then best = v end
    end
    return best
end

-- `v in lo..hi` over Comparables that are not numbers: ClosedRange.contains, by compareTo.
function ktox_inRange(lo, v, hi)
    return ktox_compare(lo, v) <= 0 and ktox_compare(v, hi) <= 0
end

-- compareValues(a, b): the scalar three-way compare, with Kotlin's null-FIRST ordering.
function ktox_compareValues(a, b)
    if a == nil and b == nil then return 0 end
    if a == nil then return -1 end
    if b == nil then return 1 end
    return ktox_compare(a, b)
end

-- compareValuesBy(a, b, selector…): compare two VALUES by the given selectors, left to right.
function ktox_compareValuesBy(a, b, ...)
    local count = select("#", ...)
    for i = 1, count do
        local sel = select(i, ...)
        local r = ktox_compareValues(sel(a), sel(b))
        if r ~= 0 then return r end
    end
    return 0
end

-- `Comparator { a, b -> … }` — the SAM literal. Wrapped so `.thenBy { … }` composes on it too.
function ktox_Comparator(fn)
    return _comparator(fn)
end

-- distinctBy: returns a list containing only elements with distinct keys (fn(element)).
-- With a comparer the seen TABLE cannot serve — a table KEY is raw identity and never consults
-- `__eq`, so structural selector keys never collapsed, even for constructed instances.
function ktox_distinctBy(t, fn, eq)
    if eq ~= nil then
        local keys, r, n = {}, {}, 0
        for i = 1, #t do
            local k = box(fn(unbox(t[i])))
            if not ktox_hasBy(keys, k, eq) then keys[n + 1] = k; n = n + 1; r[n] = t[i] end
        end
        return r
    end
    local seen, r, n = {}, {}, 0
    for i = 1, #t do
        local k = box(fn(unbox(t[i])))
        if not seen[k] then seen[k] = true; n = n + 1; r[n] = t[i] end
    end
    return r
end

-- -------------------------------------------------------------------------
-- Additional grouping / association
-- -------------------------------------------------------------------------

-- associate: creates a map from pairs returned by fn(element) → {key, value}.
function ktox_associate(t, fn, eq)
    local m = ktox_mapOf()
    for i = 1, #t do
        local pair = fn(unbox(t[i]))
        ktox_put(m, pair[1], pair[2], eq)
    end
    return m
end

-- associateWith: creates a map from each element to fn(element).
function ktox_associateWith(t, fn, eq)
    local m = ktox_mapOf()
    for i = 1, #t do ktox_put(m, t[i], fn(unbox(t[i])), eq) end
    return m
end

-- associateTo: like associate but puts results into an existing map dst.
function ktox_associateTo(t, dst, fn)
    for i = 1, #t do
        local pair = fn(unbox(t[i]))
        dst[pair[1]] = pair[2]
    end
    return dst
end

-- associateByTo: like associateBy but puts results into an existing map dst.
-- Optional valueFn transforms the value; defaults to the element itself.
function ktox_associateByTo(t, dst, keyFn, valueFn)
    for i = 1, #t do
        local key = box(keyFn(unbox(t[i])))
        dst[key] = valueFn and box(valueFn(unbox(t[i]))) or t[i]
    end
    return dst
end

-- associateWithTo: like associateWith but puts results into an existing map dst.
function ktox_associateWithTo(t, dst, fn)
    for i = 1, #t do dst[t[i]] = box(fn(unbox(t[i]))) end
    return dst
end

-- groupByTo: like groupBy but puts results into an existing map dst.
function ktox_groupByTo(t, dst, fn)
    for i = 1, #t do
        local k = box(fn(unbox(t[i])))
        if dst[k] == nil then dst[k] = {} end
        local g = dst[k]; g[#g + 1] = t[i]
    end
    return dst
end

-- groupingBy: Kotlin's Grouping, the source and its key selector. Nothing is grouped until an operation on it
-- aggregates, and each operation is aggregateTo with its own operation, as Kotlin defines them. This answered the
-- COUNTS eagerly, so `eachCount()` on it called a method nothing defines and `fold` reached the list fold.
function ktox_groupingBy(t, keyOf)
    return { __ktox_grouping_source = t, __ktox_grouping_keyOf = keyOf }
end

-- aggregateTo: each element in order hands the operation (key, accumulator, element, first), and its answer becomes the
-- key's entry in dest; `first` is whether dest held no entry for the key. Keys and values are boxed as a map's are: a
-- null key is a key, and a null accumulator is an entry (the next element is not `first`). `eq` is the KEY comparer for
-- a key that compares structurally; the operation gets the element's own key, as Kotlin hands it.
function ktox_grouping_aggregateTo(g, dest, op, eq)
    local src, keyOf = g.__ktox_grouping_source, g.__ktox_grouping_keyOf
    -- Any Iterable: a list, or a sequence's (the runtime's Sequence.groupingBy groups its asIterable()).
    for _, e in ktox_iter(src) do
        local k = keyOf(e)
        local slot = box(k)
        if eq ~= nil then slot = ktox_entryBy(dest, slot, eq) or slot end
        local held = dest[slot]
        dest[slot] = box(op(k, unbox(held), e, held == nil))
    end
    return dest
end

function ktox_grouping_aggregate(g, op, eq)
    return ktox_grouping_aggregateTo(g, ktox_mapOf(), op, eq)
end

function ktox_grouping_foldTo(g, dest, initial, op, eq)
    return ktox_grouping_aggregateTo(g, dest, function(_, acc, e, first)
        if first then acc = initial end
        return op(acc, e)
    end, eq)
end

function ktox_grouping_fold(g, initial, op, eq)
    return ktox_grouping_foldTo(g, ktox_mapOf(), initial, op, eq)
end

function ktox_grouping_foldBySelectorTo(g, dest, initialOf, op, eq)
    return ktox_grouping_aggregateTo(g, dest, function(k, acc, e, first)
        if first then acc = initialOf(k, e) end
        return op(k, acc, e)
    end, eq)
end

function ktox_grouping_foldBySelector(g, initialOf, op, eq)
    return ktox_grouping_foldBySelectorTo(g, ktox_mapOf(), initialOf, op, eq)
end

function ktox_grouping_reduceTo(g, dest, op, eq)
    return ktox_grouping_aggregateTo(g, dest, function(k, acc, e, first)
        if first then return e end
        return op(k, acc, e)
    end, eq)
end

function ktox_grouping_reduce(g, op, eq)
    return ktox_grouping_reduceTo(g, ktox_mapOf(), op, eq)
end

function ktox_grouping_eachCountTo(g, dest, eq)
    return ktox_grouping_foldTo(g, dest, 0, function(acc) return acc + 1 end, eq)
end

function ktox_grouping_eachCount(g, eq)
    return ktox_grouping_eachCountTo(g, ktox_mapOf(), eq)
end

-- -------------------------------------------------------------------------
-- Additional slicing / building
-- -------------------------------------------------------------------------

-- takeWhile: takes elements while fn(element) is truthy.
function ktox_takeWhile(t, fn)
    local r, n = {}, 0
    for i = 1, #t do
        if not fn(unbox(t[i])) then break end
        n = n + 1; r[n] = t[i]
    end
    return r
end

-- dropWhile: drops elements while fn(element) is truthy, then returns the rest.
function ktox_dropWhile(t, fn)
    local i, len = 1, #t
    while i <= len and fn(unbox(t[i])) do i = i + 1 end
    local r, n = {}, 0
    for j = i, len do n = n + 1; r[n] = t[j] end
    return r
end

-- Kotlin's `require(size > 0)` / `require(step > 0)` for chunked and windowed. A size of 0 used to
-- return {} (chunked) or loop forever (windowed) instead of reporting the bad argument.
local function _requirePositiveWindow(size, step)
    if size <= 0 then
        ktox_throw("IllegalArgumentException", "size " .. tostring(size) .. " must be greater than zero.")
    end
    if step ~= nil and step <= 0 then
        ktox_throw("IllegalArgumentException", "step " .. tostring(step) .. " must be greater than zero.")
    end
end

-- chunked: splits the sequence into non-overlapping chunks of the given size, optionally mapping
-- each chunk through `transform`.
--
-- The `step`/`partialWindows` slots exist so the EMITTER can fill every parameter positionally from
-- the RESOLVED argument list and put the trailing lambda in the transform slot — Kotlin's
-- chunked(size, transform) has no step, and a positional argAt is exactly what put the transform in
-- `step` before. The transform used to be ignored outright: `chunked(2) { it.size }` answered
-- [[3, 1], [2]] where Kotlin answers [2, 1] — lists where the caller expected numbers.
function ktox_chunked(t, size, step, partialWindows, transform)
    _requirePositiveWindow(size)
    local r, n, len = {}, 0, #t
    local i = 1
    while i <= len do
        n = n + 1
        local chunk = {}
        local cn = 0
        for j = i, math.min(i + size - 1, len) do cn = cn + 1; chunk[cn] = t[j] end
        r[n] = transform ~= nil and transform(chunk) or chunk
        i = i + size
    end
    return r
end

-- windowed: returns all windows of the given size with optional step, partial-window control and
-- a per-window transform. The transform used to land in `step`, so `windowed(2) { it.size }` was
-- "attempt to perform arithmetic __add on number and function".
function ktox_windowed(t, size, step, partialWindows, transform)
    if step == nil then step = 1 end
    _requirePositiveWindow(size, step)
    local r, rn, len = {}, 0, #t
    local i = 1
    while i <= len do
        local window, wn = {}, 0
        for j = i, math.min(i + size - 1, len) do wn = wn + 1; window[wn] = t[j] end
        if wn == size or partialWindows then
            rn = rn + 1
            r[rn] = transform ~= nil and transform(window) or window
        end
        i = i + step
    end
    return r
end

-- zipWithNext: zips each element with the next one.
-- Optional fn(a, b) transforms each pair; otherwise returns {a, b} tables.
function ktox_zipWithNext(t, fn)
    local r, n, len = {}, 0, #t
    for i = 1, len - 1 do
        local a, b = unbox(t[i]), unbox(t[i + 1])
        n = n + 1
        r[n] = fn ~= nil and box(fn(a, b)) or ktox_pairOf(a, b)
    end
    return r
end

-- withIndex: returns a list of IndexedValue records (0-based index, Kotlin-style), each carrying BOTH
-- faces — `[1]`/`[2]` for `(i, v)` destructuring AND index/value for property reads. This produced
-- positional pairs only while ktox_sequence.lua's version produced keyed records only, so `it.index`
-- read nil over a list and `(i, v)` read nils over a sequence — the same Kotlin code wrong on one side
-- or the other depending on the receiver.
-- Kotlin's IndexedValue, which `withIndex` answers: the record a destructuring `(i, v)` takes apart by position, read
-- by name and printed as the data class it is.
ktox_IndexedValue = {}
ktox_IndexedValue.__index = ktox_IndexedValue
ktox_IndexedValue.__ktox_class_name = "IndexedValue"
ktox_IndexedValue.__tostring = function(e)
    return "IndexedValue(index=" .. ktox_tostring(e.index) .. ", value=" .. ktox_tostring(e.value) .. ")"
end
ktox_IndexedValue.__ktox_eq = function(a, b)
    if rawequal(a, b) then return true end
    if type(a) ~= "table" or type(b) ~= "table" then return false end
    return a.index == b.index and ktox_deepEquals(a.value, b.value)
end
ktox_IndexedValue.__eq = ktox_IndexedValue.__ktox_eq

function ktox_indexedValue(i, v)
    return setmetatable({[1] = i, [2] = v, index = i, value = v}, ktox_IndexedValue)
end

function ktox_withIndex(t)
    local r, n = {}, #t
    for i = 1, n do
        r[i] = ktox_indexedValue(i - 1, unbox(t[i]))
    end
    return r
end

-- unzip: splits a list of {first, second} pairs into two separate lists.
function ktox_unzip(t)
    local first, second, n = {}, {}, #t
    for i = 1, n do
        local p = unbox(t[i])
        first[i] = box(p[1]); second[i] = box(p[2])
    end
    return ktox_pairOf(first, second)
end

-- Collection randomness prefers the HOST engine's seeded RNG (dota's RandomInt);
-- bare math.random is unseeded in some embedded VMs and deals the same hand
-- every run.
function ktox_randint(n)
    if RandomInt ~= nil then return RandomInt(1, n) end
    return math.random(n)
end

-- shuffled: returns a randomly shuffled copy of the sequence.
function ktox_shuffled(t)
    local r, n = {}, #t
    for i = 1, n do r[i] = t[i] end
    for i = n, 2, -1 do
        local j = ktox_randint(i)
        r[i], r[j] = r[j], r[i]
    end
    return r
end

-- partition: splits elements into two lists: {matching, not-matching}.
function ktox_partition(t, fn)
    local yes, no = {}, {}
    local yn, nn = 0, 0
    for i = 1, #t do
        if fn(unbox(t[i])) then yn = yn + 1; yes[yn] = t[i]
        else nn = nn + 1; no[nn] = t[i] end
    end
    return ktox_pairOf(yes, no)
end

-- onEach: calls fn(element) for each element and returns the original collection.
function ktox_onEach(t, fn)
    for i = 1, #t do fn(unbox(t[i])) end
    return t
end

-- onEachIndexed: calls fn(index, element) for each element and returns the original collection.
-- The index is KOTLIN's 0-based one (#93), as in every other *Indexed helper here. This helper and
-- ktox_runningReduceIndexed were the last two still passing lua's 1-based `i`, so
-- `onEachIndexed { i, _ -> seen.add(i) }` answered 1|2 where Kotlin answers 0|1 — no error, just an
-- index wrong by one everywhere it travels.
function ktox_onEachIndexed(t, fn)
    for i = 1, #t do fn(i - 1, unbox(t[i])) end
    return t
end

-- plusElement: returns a new list with the single element appended.
function ktox_plusElement(t, elem)
    local n = #t
    local r = {}
    for i = 1, n do r[i] = t[i] end
    r[n + 1] = box(elem)
    return r
end

-- minusElement: returns a new list with the first occurrence of elem removed.
function ktox_minusElement(t, elem, eq)
    local r, n, removed = {}, 0, false
    for i = 1, #t do
        if not removed and slotEq(t[i], box(elem), eq) then removed = true
        else n = n + 1; r[n] = t[i] end
    end
    return r
end

-- toCollection: adds all elements to dst, which keeps one of each when it is a set, and returns dst.
function ktox_toCollection(t, dst, eq)
    if _ktox_sets[dst] then
        for i = 1, #t do ktox_addUnique(dst, t[i], eq) end
        return dst
    end
    local n = #dst
    for i = 1, #t do n = n + 1; dst[n] = t[i] end
    return dst
end

-- toSet: returns an array-table of distinct elements (set semantics).
function ktox_toSet(t, eq)
    return ktox_markSet(ktox_distinct(t, eq))
end

-- toHashSet: returns a set (same as toSet in Lua).
function ktox_toHashSet(t, eq)
    return ktox_markSet(ktox_distinct(t, eq))
end

-- toMutableList: returns a mutable copy (same as toList in Lua).
function ktox_toMutableList(t)
    return ktox_toList(t)
end

-- toMutableSet: returns a mutable set (same as toSet in Lua).
function ktox_toMutableSet(t, eq)
    return ktox_markSet(ktox_distinct(t, eq))
end

-- toSortedSet / sortedSetOf: a SORTED set - Kotlin's TreeSet - whose elements stay in the order `cmp` gives them
-- (natural order without one) on every later add: ktox_addUnique reads the comparer the set was made with
-- (_ktox_sorted) and inserts at the sorted position. Sorting the distinct elements once was `sortedSetOf(3, 1)`
-- right and `sortedSetOf(3, 1).apply { add(2) }` [1, 3, 2]. The optional trailing `eq` is the element comparer.
function ktox_toSortedSetWith(t, cmp, eq)
    cmp = cmp or ktox_compareValues
    local r = ktox_markSet({})
    _ktox_sorted[r] = cmp
    for i = 1, #t do ktox_addUnique(r, unbox(t[i])) end
    return r
end

function ktox_toSortedSet(t, eq)
    return ktox_toSortedSetWith(t, nil, eq)
end

ktox_sortedSetOf = ktox_toSortedSetWith

-- requireNoNulls: asserts that no element is nil and returns the collection unchanged.
function ktox_requireNoNulls(t)
    for i = 1, #t do
        if t[i] == nil or t[i] == ktox_null then
            ktox_throw("IllegalArgumentException", "null element found at index " .. tostring(i) .. ".")
        end
    end
    return t
end

-- ifEmpty: returns the collection if non-empty; otherwise calls and returns defaultFn().
function ktox_ifEmpty(t, defaultFn)
    if #t == 0 then return defaultFn() end
    return t
end

-- orEmpty: returns the collection, or an empty table if it is nil.
function ktox_orEmpty(t)
    if t == nil then return {} end
    return t
end

-- asIterable: returns the collection as-is (already iterable in Lua).
function ktox_asIterable(t)
    return t
end

-- constrainOnce: in Kotlin sequences, constrains to a single iteration; no-op here.
function ktox_constrainOnce(t)
    return t
end

-- -------------------------------------------------------------------------
-- Map / table-as-dictionary
--
-- INSERTION ORDER. Kotlin's mapOf/mutableMapOf are LinkedHashMaps, so every iteration face
-- observes insertion order; lua's pairs() walks hash order. An ordered map here carries a
-- SIDECAR living entirely in its METATABLE — never as table fields, so the raw table stays a
-- plain wire-shaped map (Valve's CustomGameEventManager serializes raw fields and drops the
-- metatable):
--   mt.__ktox_keys : the keys, in first-insertion order
--   mt.__ktox_kset : the same keys as a set, so membership is O(1)
--   mt.__newindex  : ktox_mapAppendKey (one shared global function)
-- __newindex fires exactly and only on ABSENT-key writes — precisely when insertion order
-- changes — so every write path (raw `m[k] = v`, ktox_put, ktox_putAll, helpers writing into
-- maps) maintains the sidecar with no cooperation from the writer.
--
-- INVARIANT (loud, per the design): all writes into a sidecar-carrying map must be normal
-- assignments. A foreign rawset() (or a C-side write) lands in the table but off the key list,
-- and ordered iteration silently DROPS it. No transpiled or engine path does this today — a
-- wire-received map is metatable-less and iterates by pairs() — but if that is ever violated,
-- the fix is a union walk (key list first, then pairs() for unlisted keys) in ktox_mpairs.
--
-- A metatable-less map stays plain FOREVER: helpers never create a sidecar on a non-empty
-- plain map (a partial key list is worse than none) and ktox_mpairs degrades to pairs() for it.
-- -------------------------------------------------------------------------

-- mapAppendKey: the shared __newindex of every ordered map. Fires only on absent-key writes.
-- A nil value never lists the key (a map entry whose value is nil does not exist); a key that
-- was raw-nil'd and re-put is already in the key set, so it keeps its ORIGINAL list position —
-- matching Kotlin's put-on-existing-key given the pre-existing nil-value divergence.
function ktox_mapAppendKey(t, k, v)
    if v ~= nil then
        local mt = getmetatable(t)
        local kset = mt.__ktox_kset
        if kset[k] == nil then
            kset[k] = true
            local keys = mt.__ktox_keys
            keys[#keys + 1] = k
        end
    end
    rawset(t, k, v)
end

-- mapOf: constructs an ORDERED map from {key, value} records, in argument order. Duplicate
-- keys keep the FIRST key's position and the LAST value, which is LinkedHashMap's contract.
-- ONE table of {key, value} records, never varargs: lua caps a CALL at ~250 arguments
-- (register-bound, luaj stricter still), and a generated config map blew straight past it.
-- A table constructor SETLIST-batches without any such ceiling.
-- The runtime kind of a value typed Any, for `is Map` / `is Pair` / `is List`: an ordered map carries its key sidecar,
-- a Pair and a Triple their own metatables, a class instance its class, and a plain array is a list (or a set - one
-- array shape here, documented).
function ktox_isMapValue(v)
    if type(v) ~= "table" then return false end
    local mt = getmetatable(v)
    return type(mt) == "table" and rawget(mt, "__ktox_keys") ~= nil
end
function ktox_isPairValue(v)
    return type(v) == "table" and getmetatable(v) == ktox_Pair
end
function ktox_isTripleValue(v)
    return type(v) == "table" and getmetatable(v) == ktox_Triple
end
function ktox_isListValue(v)
    if type(v) ~= "table" or getmetatable(v) ~= nil then return false end
    return #v > 0 or next(v) == nil
end

function ktox_mapOf(entries)
    local m = setmetatable({}, {
        __newindex = ktox_mapAppendKey,
        __ktox_keys = {},
        __ktox_kset = {},
    })
    if entries ~= nil then
        for i = 1, #entries do
            local p = entries[i]
            m[box(p[1])] = box(p[2])
        end
    end
    return m
end

-- The sidecar write of a SORTED map: a new key goes where the map's comparer puts it among the keys, not last. A
-- SORTED map holds one key of what its comparer cannot tell apart, as Kotlin's TreeMap does: `put("cd", 2)` beside
-- "ab" under compareBy { it.length } replaces ab's value and keeps the key "ab", and a removal through "cd" removes
-- "ab". The table holds the keys themselves, so a key it does not hold is written through the one it does.
function ktox_sortedMapAppendKey(t, k, v)
    local mt = getmetatable(t)
    local keys = mt.__ktox_keys
    local at, held = ktox_sortedPosition(keys, #keys, k, mt.__ktox_cmp)
    if held then
        local existing = keys[at]
        if v == nil then
            rawset(t, existing, nil)
            mt.__ktox_kset[existing] = nil
            table.remove(keys, at)
        else
            rawset(t, existing, v)
        end
        return
    end
    if v ~= nil then
        mt.__ktox_kset[k] = true
        table.insert(keys, at, k)
    end
    rawset(t, k, v)
end

-- And a key the table does not hold is READ through the one it does that compares equal.
function ktox_sortedMapHeldValue(t, k)
    local mt = getmetatable(t)
    local keys = mt.__ktox_keys
    local at, held = ktox_sortedPosition(keys, #keys, k, mt.__ktox_cmp)
    if held then return rawget(t, keys[at]) end
    return nil
end

-- sortedMapOf / toSortedMap: a SORTED map - Kotlin's TreeMap - whose keys stay in the order `cmp` gives them
-- (natural order without one) on every later put: the sidecar is written by ktox_sortedMapAppendKey, so ktox_mpairs,
-- keys, entries and the map's text walk the keys in that order for the map's whole life.
function ktox_sortedMapOf(entries, cmp)
    cmp = cmp or ktox_compareValues
    local m = setmetatable({}, {
        __newindex = ktox_sortedMapAppendKey,
        __index = ktox_sortedMapHeldValue,
        __ktox_keys = {},
        __ktox_kset = {},
        __ktox_cmp = cmp,
    })
    _ktox_sorted[m] = cmp
    if entries ~= nil then
        for i = 1, #entries do
            local p = entries[i]
            m[box(p[1])] = box(p[2])
        end
    end
    return m
end

function ktox_toSortedMapWith(m, cmp, eq)
    local r = ktox_sortedMapOf(nil, cmp)
    for k, v in ktox_mpairs(m) do
        if eq == nil then r[k] = v else ktox_put(r, k, v, eq) end
    end
    return r
end

function ktox_toSortedMap(m, eq)
    return ktox_toSortedMapWith(m, nil, eq)
end

-- TreeMap(sortedMap) / TreeSet(sortedSet): a copy ordered by the SOURCE's own comparer, as Java's constructors taking
-- a sorted source are.
function ktox_sortedCopyOfMap(m)
    return ktox_toSortedMapWith(m, _ktox_sorted[m])
end

function ktox_sortedCopyOfSet(t)
    return ktox_toSortedSetWith(t, _ktox_sorted[t])
end

-- mpairs: the order-observing iteration over a map. Walks the sidecar's key list in insertion
-- order (skipping a key whose value was raw-nil'd) when the map carries one, and degrades to
-- plain pairs() for a metatable-less map — the contract a wire round-tripped map relies on.
function ktox_mpairs(m)
    local mt = getmetatable(m)
    local keys = type(mt) == "table" and rawget(mt, "__ktox_keys") or nil
    if keys == nil then return pairs(m) end
    local i = 0
    return function()
        while true do
            i = i + 1
            local k = keys[i]
            if k == nil then return nil end
            local v = rawget(m, k)
            if v ~= nil then return k, v end
        end
    end
end

-- entryBy: the EXISTING key of `m` that compares equal to `key` under `eq`, or nil. The lua twin
-- of the JS runtime's ktox_entryBy and the one lookup behind every keyed member below: lua table
-- indexing is raw identity, so a structurally-equal record key is only findable by scanning. The
-- raw index stays the fast path — a map never holds a nil value, so `m[key] ~= nil` IS presence.
function ktox_entryBy(m, key, eq)
    local bk = box(key)
    if m[bk] ~= nil then return bk end
    -- A key equal only to itself is the one the lookup above finds, or none.
    if eq == ktox_OwnEquality.__ktox_eq and ktox_identityEqual(key) then return nil end
    for k in pairs(m) do
        if slotEq(k, bk, eq) then return k end
    end
    return nil
end

-- containsKey: true if the map has a non-nil value for key.
-- get: Kotlin Map.get — plain key lookup (maps use raw keys; never a method call).
-- Every keyed member takes the optional trailing `eq` the KEY comparer gate names: without it a
-- record key structurally held read nil — the quietest failure available, because an absent entry
-- is exactly what every Kotlin-shaped consumer expects nil to mean.
function ktox_get(m, key, eq)
    local v = m[box(key)]
    if v ~= nil or eq == nil then return unbox(v) end
    local k = ktox_entryBy(m, key, eq)
    if k == nil then return nil end
    return unbox(m[k])
end

--- Whether the map HAS the key, which is not whether its value reads as something: an entry holding
--- a null is an entry, and every face that asks about presence rather than about the value asks here.
function ktox_hasKey(m, key, eq)
    if m[box(key)] ~= nil then return true end
    return eq ~= nil and ktox_entryBy(m, key, eq) ~= nil
end

-- getValue: Kotlin Map.getValue -- LOUD on a missing key (Kotlin throws NoSuchElementException).
function ktox_getValue(m, key, eq)
    if not ktox_hasKey(m, key, eq) then
        ktox_throw("NoSuchElementException", "Key " .. tostring(key) .. " is missing in the map.")
    end
    return ktox_get(m, key, eq)
end

-- put: Kotlin MutableMap.put — writes the key, returning the PREVIOUS value (Kotlin contract).
-- With a comparer the write lands on the EXISTING structural key (LinkedHashMap's contract:
-- the first insertion keeps the slot).
function ktox_put(m, key, value, eq)
    local k = eq ~= nil and ktox_entryBy(m, key, eq) or box(key)
    local old = m[k]
    m[k] = box(value)
    return unbox(old)
end

-- putIfAbsent: Kotlin MutableMap.putIfAbsent — writes only when the key is absent, answering the
-- PREVIOUS value (nil when it wrote).
function ktox_putIfAbsent(m, key, value, eq)
    if ktox_hasKey(m, key, eq) then return ktox_get(m, key, eq) end
    ktox_put(m, key, value, eq)
    return nil
end

function ktox_containsKey(m, key, eq)
    return ktox_hasKey(m, key, eq)
end

-- containsValue: true if any value in the map equals value.
function ktox_containsValue(m, value)
    local bv = box(value)
    for _, v in pairs(m) do
        if v == bv then return true end
    end
    return false
end

-- getOrDefault: returns m[key] when present, otherwise default.
function ktox_getOrDefault(m, key, default, eq)
    if ktox_hasKey(m, key, eq) then return ktox_get(m, key, eq) end
    return default
end

-- getOrElse: returns m[key] when present, otherwise the result of fn().
function ktox_getOrElse(m, key, fn, eq)
    local v = ktox_get(m, key, eq)
    if v ~= nil then return v end
    return fn()
end

-- ktox_entryRecord: the one entry shape every entry-taking map op hands its callback.
--
-- Kotlin passes a Map.Entry, so `it.key` / `it.value` is the canonical idiom AND `(k, v)`
-- destructuring must work on the same object. This record carries BOTH faces — the named fields
-- and [1]/[2] — so either destructuring stamp resolves against it. Built per entry inside the
-- helper, so there is no double-evaluation exposure.
-- An entry is no list: it prints `key=value`, and is equal to an entry of the same key and value.
local KtoxEntry = {}
KtoxEntry.__tostring = function(e) return ktox_tostring(e.key) .. "=" .. ktox_tostring(e.value) end
KtoxEntry.__ktox_eq = function(a, b)
    if rawequal(a, b) then return true end
    if type(a) ~= "table" or type(b) ~= "table" then return false end
    return ktox_anyEquals(a.key, b.key) and ktox_anyEquals(a.value, b.value)
end
KtoxEntry.__eq = KtoxEntry.__ktox_eq

function ktox_entryRecord(k, v)
    local rk, rv = unbox(k), unbox(v)
    return setmetatable({key = rk, value = rv, rk, rv}, KtoxEntry)
end

-- mapValues: creates a new map with the same keys but fn(entry) as values.
--
-- The helper used to invoke fn(key, value) while the emitter rendered a ONE-parameter lambda for
-- the non-destructured form, so `it` bound to the KEY and `it.value` was nil: either nil
-- arithmetic, or a map of all-nil values — which in Lua IS an empty map, the silent shape. Kotlin
-- hands this lambda an entry, so the contract is ONE argument. That also makes every other
-- entry-taking op over a map (mapNotNull/sortedBy/maxByOrNull/sumOf) correct for free.
function ktox_mapValues(m, fn)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do r[k] = box(fn(ktox_entryRecord(k, v))) end
    return r
end

-- mapKeys: creates a new map with fn(entry) as keys and the same values.
function ktox_mapKeys(m, fn)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do r[box(fn(ktox_entryRecord(k, v)))] = v end
    return r
end

-- mapSize: the number of ENTRIES in a map.
--
-- `#(m)` is 0 for a string-keyed table, so `map.size` answered a plain wrong NUMBER with no error
-- anywhere — and it was right by ACCIDENT whenever the keys happened to be 1..n, which is what
-- kept it hidden. `m.keys.size` (the other spelling of the same question) was always correct.
function ktox_mapSize(m)
    if type(m) == "string" then return #m end
    local n = 0
    for _ in pairs(m) do n = n + 1 end
    return n
end

-- mapMinus: map - collection-of-keys → new map without any of those keys.
--
-- ktox_minus's map branch compares `k ~= elem` with elem a TABLE, so no key ever matched and the
-- whole map came back as a "filtered" copy. The scalar `map - key` form stays in ktox_minus. The
-- discriminator cannot come from the runtime — a Pair and a list of keys are both `#t > 0` tables —
-- so the emitter selects this helper from the operand's TYPE, the way ktox_mapPlus already is.
function ktox_mapMinus(m, keys, eq)
    if eq ~= nil then
        local r = ktox_mapOf()
        for k, v in ktox_mpairs(m) do r[k] = v end
        for i = 1, #keys do ktox_removeKey(r, keys[i], eq) end
        return r
    end
    local drop = {}
    for i = 1, #keys do drop[keys[i]] = true end
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do
        if not drop[k] then r[k] = v end
    end
    return r
end

-- The map's operators by the overload the frontend bound, which core names (OPERATOR_OPERAND): one key, one pair, a
-- map. None of them asks the table what it is - a map the engine handed over, or one decoded from JSON, carries no
-- mark, and with keys that count from one it is a list to anything that counts it.
function ktox_mapMinusKey(m, key, eq)
    local r = ktox_mapOf()
    local bk = box(key)
    for k, v in ktox_mpairs(m) do
        if not slotEq(k, bk, eq) then r[k] = v end
    end
    return r
end

function ktox_mapPlusPair(m, pair, eq)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do r[k] = v end
    ktox_put(r, pair[1], pair[2], eq)
    return r
end

function ktox_mapPlusMap(m, other, eq)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do r[k] = v end
    for k, v in ktox_mpairs(other) do ktox_put(r, k, v, eq) end
    return r
end

-- mapPlusPairs: map + collection-of-pairs → new map with every pair inserted (later wins).
--
-- ktox_mapPlus tests `#m2 > 0` and so read ANY array-shaped right operand as a SINGLE Pair: a list
-- of two pairs became one entry keyed by the TABLE `{"y", 8}`. Same reason as mapMinus — the
-- overload has to be chosen at emit time, where the type is known.
function ktox_mapPlusPairs(m, pairsList, eq)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do r[k] = v end
    for i = 1, #pairsList do
        local p = pairsList[i]
        ktox_put(r, p[1], p[2], eq)
    end
    return r
end

-- putPair / putAllPairs / removeKeys: the IN-PLACE face of `map += …` / `map -= …`.
--
-- On a MutableMap receiver Kotlin binds plusAssign/minusAssign, which are put/remove — in place.
-- The emitters rebound the variable instead (`m = ktox_mapPlus(m, pair)`), so a map reached
-- through a parameter, a field or a closure never saw the write: `probe(t); t["z"]` was nil where
-- Kotlin answers 9. A read-only `var m: Map<K, V>` still rebinds, because there Kotlin really does
-- resolve `m = m + pair`.
function ktox_putPair(m, p, eq)
    ktox_put(m, p[1], p[2], eq)
    return m
end

function ktox_putAllPairs(m, pairsList, eq)
    for i = 1, #pairsList do
        local p = pairsList[i]
        ktox_put(m, p[1], p[2], eq)
    end
    return m
end

function ktox_removeKeys(m, keys, eq)
    for i = 1, #keys do ktox_removeKey(m, keys[i], eq) end
    return m
end

-- pairsToMap: List<Pair<K, V>>.toMap() → a map keyed by each pair's FIRST component.
--
-- ktox_toMap is a shallow `pairs()` copy, which on a LIST of pairs copies the NUMERIC indices and
-- produces {[1]={"a",1}, [2]={"b",2}} — every lookup by key nil. Do NOT branch inside one helper
-- on `#t`: an empty list and an empty map are the same table, which is the exact reason
-- ktox_mapPlus had to be split out of ktox_plus.
function ktox_pairsToMap(pairsList, eq)
    local r = ktox_mapOf()
    for i = 1, #pairsList do
        local p = pairsList[i]
        ktox_put(r, p[1], p[2], eq)
    end
    return r
end

-- filterKeys: keeps only entries where fn(key) is truthy.
function ktox_filterKeys(m, fn)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do
        if fn(unbox(k)) then r[k] = v end
    end
    return r
end

-- filterValues: keeps only entries where fn(value) is truthy.
function ktox_filterValues(m, fn)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do
        if fn(unbox(v)) then r[k] = v end
    end
    return r
end

-- toMap: returns a shallow copy of the map table. With a comparer, structurally-equal keys merge
-- during the copy — the face `HashMap(m)` takes for a wire map whose keys never went through put.
function ktox_toMap(m, eq)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do
        if eq == nil then r[k] = v else ktox_put(r, k, v, eq) end
    end
    return r
end

-- toMutableMap: the same COPY. Registered in MAP_FUNCTIONS with no helper behind it, so every
-- `m.toMutableMap()` emitted a call to a nil global — the sixteenth instance of #235's
-- registered-but-absent defect, found by LuaLibraryHelperCoverageTest rather than by a crash.
ktox_toMutableMap = ktox_toMap

-- keys: returns an array of the map's keys.
function ktox_keys(m)
    local r, n = {}, 0
    for k in ktox_mpairs(m) do n = n + 1; r[n] = k end
    return ktox_markSet(r)
end

-- values: returns an array of the map's values.
function ktox_values(m)
    local r, n = {}, 0
    for _, v in ktox_mpairs(m) do n = n + 1; r[n] = v end
    return r
end

-- entries: returns an array of entry records — matching the transpiler's emission of Kotlin
-- `Map.Entry.key` / `.value` property reads on the elements. The record carries [1]/[2] as well,
-- so a `(k, v)` destructured lambda over `map.entries` resolves against the SAME object.
-- Map.toList(): the map's entries as Pairs, in its order.
function ktox_mapToPairs(m)
    local r, n = {}, 0
    for k, v in ktox_mpairs(m) do n = n + 1; r[n] = ktox_pairOf(unbox(k), unbox(v)) end
    return r
end

function ktox_entries(m)
    local r, n = {}, 0
    for k, v in ktox_mpairs(m) do n = n + 1; r[n] = ktox_entryRecord(k, v) end
    return ktox_markSet(r)
end

-- -------------------------------------------------------------------------
-- Map / table-as-dictionary – functional programming
-- -------------------------------------------------------------------------

-- mapForEach: calls fn(key, value) for each map entry.
function ktox_mapForEach(m, fn)
    for k, v in ktox_mpairs(m) do fn(unbox(k), unbox(v)) end
end

-- mapFilter: returns a new map keeping entries where fn(key, value) is truthy. The lambda reads a null as null.
function ktox_mapFilter(m, fn)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do
        if fn(unbox(k), unbox(v)) then r[k] = v end
    end
    return r
end

-- mapFilterEntry: the ENTRY-lambda spelling of mapFilter — `m.filter { it.value > 0 }`.
--
-- Kotlin's Map.filter answers a MAP, so this one cannot go through the entry-array materialization
-- the other iterable ops use (that yields a LIST). Only the callback shape differs from mapFilter:
-- one entry record instead of (key, value).
function ktox_mapFilterEntry(m, fn)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do
        if fn(ktox_entryRecord(k, v)) then r[k] = v end
    end
    return r
end

-- mapFilterNotEntry: the inverse of mapFilterEntry, likewise answering a MAP.
function ktox_mapFilterNotEntry(m, fn)
    local r = ktox_mapOf()
    for k, v in ktox_mpairs(m) do
        if not fn(ktox_entryRecord(k, v)) then r[k] = v end
    end
    return r
end

-- mapTransform: collects fn(key, value) results into a list.
function ktox_mapTransform(m, fn)
    local r, n = {}, 0
    for k, v in ktox_mpairs(m) do n = n + 1; r[n] = box(fn(unbox(k), unbox(v))) end
    return r
end

-- mapFlatMap: flat-maps fn(key, value) → list into a single list.
function ktox_mapFlatMap(m, fn)
    local r, n = {}, 0
    for k, v in ktox_mpairs(m) do
        local inner = fn(unbox(k), unbox(v))
        for i = 1, #inner do n = n + 1; r[n] = inner[i] end
    end
    return r
end

-- mapAny, mapAll, mapNone and mapCount ask fn(key, value) of the entries in the order they were put, as Kotlin does:
-- a lambda that records what it is asked, or stops the walk, sees the map's own order.
-- mapAny: true if fn(key, value) is truthy for at least one entry.
function ktox_mapAny(m, fn)
    for k, v in ktox_mpairs(m) do if fn(unbox(k), unbox(v)) then return true end end
    return false
end

-- mapAll: true if fn(key, value) is truthy for every entry.
function ktox_mapAll(m, fn)
    for k, v in ktox_mpairs(m) do if not fn(unbox(k), unbox(v)) then return false end end
    return true
end

-- mapNone: true if fn(key, value) is falsy for every entry.
function ktox_mapNone(m, fn)
    for k, v in ktox_mpairs(m) do if fn(unbox(k), unbox(v)) then return false end end
    return true
end

-- mapCount: number of entries, or number where fn(key, value) is truthy.
function ktox_mapCount(m, fn)
    local n = 0
    if fn == nil then
        for _ in pairs(m) do n = n + 1 end
    else
        for k, v in ktox_mpairs(m) do if fn(unbox(k), unbox(v)) then n = n + 1 end end
    end
    return n
end

-- isEmpty: true when the map has no entries or the string is empty.
function ktox_isEmpty(m)
    if type(m) == "string" then return #m == 0 end
    return next(m) == nil
end

-- isNotEmpty: true when the map has at least one entry or the string is non-empty.
function ktox_isNotEmpty(m)
    if type(m) == "string" then return #m > 0 end
    return next(m) ~= nil
end

-- isNullOrEmpty: true when t is nil, empty string, or has no elements / entries.
-- Works for strings, sequences (lists) and string-keyed maps.
function ktox_isNullOrEmpty(t)
    if t == nil then return true end
    if type(t) == "string" then return #t == 0 end
    return next(t) == nil
end

-- putAll: copies all entries from other into m (mutating).
function ktox_putAll(m, other, eq)
    for k, v in ktox_mpairs(other) do ktox_put(m, k, v, eq) end
end

-- getOrPut: returns m[key] when present; otherwise calls fn(), stores the
-- result under key, and returns it.
function ktox_getOrPut(m, key, fn, eq)
    local v = ktox_get(m, key, eq)
    if v ~= nil then return v end
    v = fn()
    ktox_put(m, key, v, eq)
    return v
end

-- -------------------------------------------------------------------------
-- String functions
-- -------------------------------------------------------------------------

-- matches: returns true if the entire string s matches the Lua pattern p.
-- Corresponds to Kotlin's String.matches(Regex) / infix `matches`.
function ktox_matches(s, p)
    if type(p) == "table" and p.matches then return p:matches(s) end
    return string.match(s, "^" .. p .. "$") ~= nil
end

-- uppercase / toUpperCase: returns the string in upper case.
function ktox_uppercase(s)
    return string.upper(s)
end
ktox_toUpperCase = ktox_uppercase

-- lowercase / toLowerCase: returns the string in lower case.
function ktox_lowercase(s)
    return string.lower(s)
end
ktox_toLowerCase = ktox_lowercase

-- The trim family. Kotlin's argument is a Char VARARG or a PREDICATE, and both used to be dropped on
-- the floor: `"xxaxx".trim('x')` emitted `ktox_trim("xxaxx", 'x')` against a one-parameter helper and
-- answered the whole receiver back, whitespace-trimmed (KTOX-ISSUES #235).
--
-- `chars` is a single character, a table of them, or nil; `predicate` is a function or nil. With
-- neither, the trimmed set is whitespace, which is Kotlin's no-argument overload.
local function _ktox_trim_predicate(chars, predicate)
    if predicate ~= nil then return predicate end
    if chars == nil then return function(c) return c:match("%s") ~= nil end end
    if type(chars) == "string" then return function(c) return c == chars end end
    return function(c)
        for i = 1, #chars do if chars[i] == c then return true end end
        return false
    end
end

local function _ktox_trim(s, chars, predicate, fromStart, fromEnd)
    local drop = _ktox_trim_predicate(chars, predicate)
    local first, last = 1, #s
    if fromStart then
        while first <= last and drop(s:sub(first, first)) do first = first + 1 end
    end
    if fromEnd then
        while last >= first and drop(s:sub(last, last)) do last = last - 1 end
    end
    return s:sub(first, last)
end

function ktox_trim(s, chars, predicate)
    return _ktox_trim(s, chars, predicate, true, true)
end

function ktox_trimStart(s, chars, predicate)
    return _ktox_trim(s, chars, predicate, true, false)
end

function ktox_trimEnd(s, chars, predicate)
    return _ktox_trim(s, chars, predicate, false, true)
end

-- trimIndent: Kotlin's String.trimIndent(), which is replaceIndent(""): the indent common to the lines that are not
-- blank is cut from every line, and the FIRST and the LAST line are dropped when blank. Those two only: every blank
-- line at either end used to be dropped, where Kotlin keeps the second.
function ktox_trimIndent(s)
    return ktox_replaceIndent(s, "")
end

-- replaceIndentByMargin: Kotlin's. A line whose first character that is not whitespace starts the margin prefix is
-- cut after the prefix and given the new indent; any other line is left as it is; the first and the last line are
-- dropped when blank.
function ktox_replaceIndentByMargin(s, newIndent, marginPrefix)
    if newIndent == nil then newIndent = "" end
    if marginPrefix == nil then marginPrefix = "|" end
    if marginPrefix:match("%S") == nil then
        error(ktox_exception("IllegalArgumentException", "marginPrefix must be non-blank string.", { IllegalArgumentException = true, RuntimeException = true, Exception = true, Throwable = true }))
    end
    local lines = ktox_lines(s)
    local out = {}
    local last = #lines
    for index, line in ipairs(lines) do
        if not ((index == 1 or index == last) and line:match("%S") == nil) then
            local first = line:find("%S")
            if first ~= nil and line:sub(first, first + #marginPrefix - 1) == marginPrefix then
                out[#out + 1] = newIndent .. line:sub(first + #marginPrefix)
            else
                out[#out + 1] = line
            end
        end
    end
    return table.concat(out, "\n")
end

-- trimMargin: Kotlin's String.trimMargin(marginPrefix = "|"), which is replaceIndentByMargin("", marginPrefix).
function ktox_trimMargin(s, marginPrefix)
    return ktox_replaceIndentByMargin(s, "", marginPrefix)
end

-- substring: returns a substring using 0-based start (inclusive) and optional
-- end (exclusive) indices, matching Kotlin's String.substring().
-- Kotlin's substring(start[, end]) checks its bounds - begin <= end <= length - and throws
-- StringIndexOutOfBoundsException; string.sub CLAMPED, so `"abc".substring(0, 5)` answered "abc" silently.
function ktox_substring(s, startIndex, endIndex)
    local length = #s
    if endIndex == nil then endIndex = length end
    if startIndex < 0 or endIndex > length or startIndex > endIndex then
        error(ktox_exception("StringIndexOutOfBoundsException",
            "begin " .. tostring(startIndex) .. ", end " .. tostring(endIndex) .. ", length " .. tostring(length),
            {IndexOutOfBoundsException = true, RuntimeException = true, Exception = true, Throwable = true}), 2)
    end
    return s:sub(startIndex + 1, endIndex)  -- Kotlin endIndex exclusive = Lua end inclusive
end

-- indexOf: for strings, returns the 0-based index of the first occurrence of sub,
-- starting at optional startIndex (0-based). For lists, returns the 0-based index
-- of the first occurrence of sub (element equality). Returns -1 if not found.
-- `ignoreCase` is the third slot on the string side, and it USED to arrive in `startIndex`: the
-- emitter rendered Kotlin's arguments positionally, so `indexOf(x, ignoreCase = true)` became
-- `ktox_indexOf(s, x, true)` — arithmetic on a boolean at best, a search from the wrong offset at
-- worst, and the flag itself ignored (KTOX-ISSUES #235). Lowercasing both sides preserves the INDEX
-- because it is byte-wise here.
function ktox_indexOf(s, sub, startIndex, ignoreCase)
    if type(s) == "table" then
        -- On a LIST receiver the third slot carries the optional element COMPARER — a list
        -- indexOf has no startIndex overload, so the slots cannot collide with the string face.
        local eq = type(startIndex) == "function" and startIndex or nil
        local bv = box(sub)
        for i = 1, #s do
            if slotEq(s[i], bv, eq) then return i - 1 end
        end
        return -1
    end
    -- A case-sensitive search is the JVM's String.indexOf: a startIndex before the start searches from 0, and one at or
    -- past the length finds only an empty needle, at the length. With ignoreCase it is Kotlin's own region scan over
    -- every index from startIndex through the length, so past the length not even an empty needle is found. A negative
    -- start must not reach string.find, which reads it as counting back from the end.
    local from = startIndex or 0
    if from < 0 then from = 0 end
    if ignoreCase then
        if from > #s then return -1 end
        s, sub = string.lower(s), string.lower(sub)
    elseif from >= #s then
        if #sub == 0 then return #s end
        return -1
    end
    local pos = s:find(sub, from + 1, true)
    if pos == nil then return -1 end
    return pos - 1
end

-- lastIndexOf: for strings, the 0-based index of the last occurrence of sub that begins at or before startIndex, or -1.
-- For lists, the 0-based index of the last element equal to sub, or -1.
function ktox_lastIndexOf(s, sub, startIndex, ignoreCase)
    if type(s) == "table" then
        -- Same comparer slot as ktox_indexOf's table branch.
        local eq = type(startIndex) == "function" and startIndex or nil
        local bv = box(sub)
        for i = #s, 1, -1 do
            if slotEq(s[i], bv, eq) then return i - 1 end
        end
        return -1
    end
    -- startIndex defaults to the last index. A case-sensitive search is the JVM's String.lastIndexOf, which clamps it to
    -- the last index a match could begin at; with ignoreCase it is Kotlin's own region scan, which clamps it to the last
    -- index instead.
    local from = startIndex
    if from == nil then from = #s - 1 end
    if ignoreCase then
        s, sub = string.lower(s), string.lower(sub)
        if from > #s - 1 then from = #s - 1 end
    elseif from > #s - #sub then
        from = #s - #sub
    end
    if from < 0 then return -1 end
    -- An empty needle occurs at every index. It must not reach the walk below: string.find clamps its start to the
    -- length, so an empty needle is found at the end forever.
    if #sub == 0 then return from end
    local found, pos = -1, 1
    while true do
        local start = s:find(sub, pos, true)
        if start == nil or start - 1 > from then return found end
        found, pos = start - 1, start + 1
    end
end

-- startsWith: true when s starts with prefix AT startIndex (0-based, default 0). The startIndex
-- overload used to be dropped, so `"abc".startsWith("bc", 1)` tested the string's own start.
function ktox_startsWith(s, prefix, startIndex, ignoreCase)
    local at = (startIndex or 0) + 1
    local window = s:sub(at, at + #prefix - 1)
    if ignoreCase then return string.lower(window) == string.lower(prefix) end
    return window == prefix
end

-- endsWith: returns true if s ends with the given suffix.
function ktox_endsWith(s, suffix, ignoreCase)
    if #suffix == 0 then return true end
    local window = s:sub(-#suffix)
    if ignoreCase then return string.lower(window) == string.lower(suffix) end
    return window == suffix
end

-- replace: every plain-text occurrence of old in s replaced with new_val, Kotlin's
-- String.replace(oldValue, newValue, ignoreCase). It walks the occurrences from the start the way
-- Kotlin does, stepping past each by the old value's length and by at least one character, so an
-- empty old value occurs before every character and once at the end: "abc" becomes "-a-b-c-".
--
-- `ignoreCase` searches lowercased copies and keeps the original text. Rendered positionally the flag
-- used to land in gsub's COUNT slot; a plain find needs no pattern escaping at all.
function ktox_replace(s, old, new_val, ignoreCase)
    local haystack, needle = s, old
    if ignoreCase then haystack, needle = string.lower(s), string.lower(old) end
    local out, at, from = {}, 1, 1
    -- The walk never starts past #s + 1, where string.find clamps its start and would find an empty
    -- old value at the end forever.
    while from <= #s + 1 do
        local found = haystack:find(needle, from, true)
        if found == nil then break end
        out[#out + 1] = s:sub(at, found - 1)
        out[#out + 1] = new_val
        at = found + #old
        from = found + math.max(#old, 1)
    end
    out[#out + 1] = s:sub(at)
    return table.concat(out)
end

-- replaceRegex: replaces all pattern matches of pattern with replacement in s.
-- Corresponds to Kotlin's String.replace(regex: Regex, replacement: String).
function ktox_replaceRegex(s, pattern, replacement)
    if type(pattern) == "table" and pattern.replace then return pattern:replace(s, replacement) end
    local escaped_repl = replacement:gsub("%%", "%%%%")
    return (s:gsub(pattern, escaped_repl))
end

-- replaceFirst: the first plain-text occurrence of old in s replaced with new_val, or s unchanged when
-- there is none: Kotlin's String.replaceFirst(oldValue, newValue, ignoreCase). An empty old value
-- occurs at 0, so "abc" becomes "-abc".
function ktox_replaceFirst(s, old, new_val, ignoreCase)
    local at = ktox_indexOf(s, old, nil, ignoreCase)
    if at < 0 then return s end
    return s:sub(1, at) .. new_val .. s:sub(at + #old + 1)
end

-- split: splits s by EVERY given delimiter, honouring Kotlin's `limit`.
--
-- `delimiters` is one string or a table of them. Two Kotlin parameters used to be lost here: the
-- vararg's second delimiter was read as the next positional slot (`split("1","2")` → the "2" became a
-- limit) and `limit` was ignored outright. Kotlin's limit is a MAXIMUM PART COUNT whose last part
-- keeps everything left unsplit — not a truncation — and 0 means no limit.
-- orEmpty on a STRING receiver: "" is its empty, not the empty TABLE ktox_orEmpty answers.
--
-- One name, two Kotlin functions (CharSequence?.orEmpty and Collection?.orEmpty), and the value is
-- nil at exactly the moment the helper would have to tell them apart — so the receiver's TYPE picks
-- the helper at emit time. Unpicked, `someString.orEmpty()` answered a table that every downstream
-- concatenation then failed on.
-- Char arithmetic. A Char is a one-character string here, so the operator cannot run on it: which
-- of the three forms this is comes from core's classification of the OPERAND TYPES, since the
-- runtime value cannot tell a Char from any other string.
function ktox_charPlus(c, n)
    return string.char(string.byte(c) + n)
end

function ktox_charMinus(c, n)
    return string.char(string.byte(c) - n)
end

function ktox_charDiff(a, b)
    return string.byte(a) - string.byte(b)
end

-- Kotlin's Int bit operations go through LuaJIT's `bit` library (Dota's VM has it). A host without it - plain Lua
-- 5.1, the LuaJ the tests run under - gets the same 32-bit semantics in arithmetic: signed results, a shift count
-- taken modulo 32, as LuaJIT's bit answers.
if bit == nil then
    local function tobit(x)
        x = x % 4294967296
        if x >= 2147483648 then return x - 4294967296 end
        return x
    end
    local function unsigned(x) return x % 4294967296 end
    local function fold(a, b, keep)
        local ua, ub, r, p = unsigned(a), unsigned(b), 0, 1
        for _ = 0, 31 do
            local ba, bb = ua % 2, ub % 2
            if keep(ba, bb) then r = r + p end
            ua = (ua - ba) / 2
            ub = (ub - bb) / 2
            p = p * 2
        end
        return tobit(r)
    end
    bit = {
        tobit = tobit,
        band = function(a, b) return fold(a, b, function(x, y) return x == 1 and y == 1 end) end,
        bor = function(a, b) return fold(a, b, function(x, y) return x == 1 or y == 1 end) end,
        bxor = function(a, b) return fold(a, b, function(x, y) return x ~= y end) end,
        bnot = function(a) return tobit(4294967295 - unsigned(a)) end,
        lshift = function(a, n)
            n = n % 32
            return tobit((unsigned(a) % 2 ^ (32 - n)) * 2 ^ n)
        end,
        rshift = function(a, n)
            n = n % 32
            return tobit(math.floor(unsigned(a) / 2 ^ n))
        end,
        arshift = function(a, n)
            n = n % 32
            return tobit(math.floor(tobit(a) / 2 ^ n))
        end,
    }
end

-- Kotlin's `'a'..'e'`: the characters from a to b inclusive, as a dense table (a CharRange).
function ktox_charRange(a, b)
    local t, n = {}, 0
    for i = string.byte(a), string.byte(b) do n = n + 1; t[n] = string.char(i) end
    return ktox_markRange(t, a, b, 1)
end

function ktox_orEmptyString(s)
    if s == nil then return "" end
    return s
end

-- ktox_split searches through _ktox_find_any_of, which is defined further down. Declaring the local
-- here is what lets this function see it; a name no local declares yet reads a global, and there is
-- none.
local _ktox_find_any_of

-- split, as Kotlin does it. `delimiters` is one string or a table of them, and `limit` a maximum part
-- count whose last part keeps everything left unsplit (0 means none); a negative limit throws. One
-- non-empty delimiter walks indexOf. Any other delimiters, several or an empty one, walk findAnyOf and
-- step one character past an empty match, so "abc" split on "" is ["", "a", "b", "c", ""]: an empty
-- delimiter matches at every position including both ends.
function ktox_split(s, delimiters, ignoreCase, limit)
    local list = delimiters
    if list == nil then list = { " " } elseif type(list) == "string" then list = { list } end
    limit = limit or 0
    if limit < 0 then
        ktox_throw("IllegalArgumentException", "Limit must be non-negative, but was " .. tostring(limit))
    end
    local r, n = {}, 0
    if #list == 1 and #list[1] > 0 then
        local delimiter = list[1]
        local nextIndex = ktox_indexOf(s, delimiter, 0, ignoreCase)
        if nextIndex == -1 or limit == 1 then return { s } end
        local current = 0
        repeat
            n = n + 1; r[n] = s:sub(current + 1, nextIndex)
            current = nextIndex + #delimiter
            if limit > 0 and n == limit - 1 then break end
            nextIndex = ktox_indexOf(s, delimiter, current, ignoreCase)
        until nextIndex == -1
        n = n + 1; r[n] = s:sub(current + 1)
        return r
    end
    local current, searchFrom, counter = 0, 0, 0
    while true do
        counter = counter + 1
        local hit = nil
        if not ((limit > 0 and counter >= limit) or searchFrom > #s) then
            hit = _ktox_find_any_of(s, list, searchFrom, ignoreCase, false)
        end
        if hit == nil then
            n = n + 1; r[n] = s:sub(current + 1)
            return r
        end
        n = n + 1; r[n] = s:sub(current + 1, hit[1])
        current = hit[1] + #hit[2]
        searchFrom = current + ((#hit[2] == 0) and 1 or 0)
    end
end

-- lines: Kotlin's String.lines(), the text between line breaks (\r\n, \n or \r). A text that ENDS with a break has
-- an empty last line, and the empty text has one empty line: both used to lose it.
function ktox_lines(s)
    local r, n = {}, 0
    local from, length = 1, #s
    while true do
        local at = string.find(s, "[\r\n]", from)
        if at == nil then
            n = n + 1; r[n] = string.sub(s, from)
            return r
        end
        n = n + 1; r[n] = string.sub(s, from, at - 1)
        if string.sub(s, at, at + 1) == "\r\n" then at = at + 1 end
        from = at + 1
        if from > length + 1 then return r end
    end
end

-- repeat: repeats the string n times.
-- Corresponds to Kotlin's String.repeat(n: Int).
function ktox_repeat(s, n)
    return string.rep(s, n)
end

-- padStart: pads s on the left with padChar (default ' ') to reach the given length.
function ktox_padStart(s, length, padChar)
    if padChar == nil then padChar = " " end
    local pad = length - #s
    if pad <= 0 then return s end
    return string.rep(padChar, pad) .. s
end

-- padEnd: pads s on the right with padChar (default ' ') to reach the given length.
function ktox_padEnd(s, length, padChar)
    if padChar == nil then padChar = " " end
    local pad = length - #s
    if pad <= 0 then return s end
    return s .. string.rep(padChar, pad)
end

-- removePrefix: removes prefix from the start of s if present.
function ktox_removePrefix(s, prefix)
    if s:sub(1, #prefix) == prefix then
        return s:sub(#prefix + 1)
    end
    return s
end

-- removeSuffix: removes suffix from the end of s if present.
function ktox_removeSuffix(s, suffix)
    if #suffix == 0 then return s end
    if s:sub(-#suffix) == suffix then
        return s:sub(1, -#suffix - 1)
    end
    return s
end

-- removeSurrounding: strips prefix AND suffix, but only when BOTH are present and s is long
-- enough to hold the two of them -- one "'" cannot be both ends of itself, so
-- ("'"):removeSurrounding("'") is "'", not "". Called with two arguments the second defaults to
-- the first, matching Kotlin's single-delimiter overload.
function ktox_removeSurrounding(s, prefix, suffix)
    if suffix == nil then suffix = prefix end
    if #s >= #prefix + #suffix and
        s:sub(1, #prefix) == prefix and
        (#suffix == 0 or s:sub(-#suffix) == suffix)
    then
        return s:sub(#prefix + 1, #s - #suffix)
    end
    return s
end

-- substringBefore: everything before the FIRST plain-text occurrence of delimiter. With no
-- occurrence the answer is missingDelimiterValue, which DEFAULTS TO THE WHOLE STRING -- that
-- missing-delimiter contract is what Kotlin's substring* family exists for.
function ktox_substringBefore(s, delimiter, missingDelimiterValue)
    local pos = s:find(delimiter, 1, true)
    if pos == nil then
        if missingDelimiterValue == nil then return s end
        return missingDelimiterValue
    end
    return s:sub(1, pos - 1)
end

-- The 1-based position of the first plain occurrence of needle in s (the last one when `last`), or nil. Kotlin's
-- lastIndexOf searches back from lastIndex, not from the length, so an empty needle occurs first at 1 but last at #s,
-- and not at all in an empty string.
local function _ktox_plain_find(s, needle, last)
    if not last then return s:find(needle, 1, true) end
    if #needle == 0 then
        if #s == 0 then return nil end
        return #s
    end
    local found, pos = nil, 1
    while true do
        local start = s:find(needle, pos, true)
        if start == nil then return found end
        found, pos = start, start + 1
    end
end

-- substringBeforeLast: everything before the LAST occurrence; same missing-delimiter rule.
function ktox_substringBeforeLast(s, delimiter, missingDelimiterValue)
    local found = _ktox_plain_find(s, delimiter, true)
    if found == nil then
        if missingDelimiterValue == nil then return s end
        return missingDelimiterValue
    end
    return s:sub(1, found - 1)
end

-- substringAfter: everything after the FIRST occurrence -- skipped by the delimiter's OWN length,
-- not by one. Same missing-delimiter rule.
function ktox_substringAfter(s, delimiter, missingDelimiterValue)
    local pos = s:find(delimiter, 1, true)
    if pos == nil then
        if missingDelimiterValue == nil then return s end
        return missingDelimiterValue
    end
    return s:sub(pos + #delimiter)
end

-- substringAfterLast: everything after the LAST occurrence; same missing-delimiter rule.
function ktox_substringAfterLast(s, delimiter, missingDelimiterValue)
    local found = _ktox_plain_find(s, delimiter, true)
    if found == nil then
        if missingDelimiterValue == nil then return s end
        return missingDelimiterValue
    end
    return s:sub(found + #delimiter)
end

-- replaceAfter / replaceAfterLast: the text after the first (or last) delimiter, replaced. No delimiter answers
-- missingDelimiterValue, which defaults to the receiver itself. A Char delimiter is a one-character string here.
function ktox_replaceAfter(s, delimiter, replacement, missingDelimiterValue)
    local pos = _ktox_plain_find(s, delimiter, false)
    if pos == nil then
        if missingDelimiterValue == nil then return s end
        return missingDelimiterValue
    end
    return s:sub(1, pos + #delimiter - 1) .. replacement
end

function ktox_replaceAfterLast(s, delimiter, replacement, missingDelimiterValue)
    local pos = _ktox_plain_find(s, delimiter, true)
    if pos == nil then
        if missingDelimiterValue == nil then return s end
        return missingDelimiterValue
    end
    return s:sub(1, pos + #delimiter - 1) .. replacement
end

-- replaceBefore / replaceBeforeLast: the text before the first (or last) delimiter, replaced; same missing rule.
function ktox_replaceBefore(s, delimiter, replacement, missingDelimiterValue)
    local pos = _ktox_plain_find(s, delimiter, false)
    if pos == nil then
        if missingDelimiterValue == nil then return s end
        return missingDelimiterValue
    end
    return replacement .. s:sub(pos)
end

function ktox_replaceBeforeLast(s, delimiter, replacement, missingDelimiterValue)
    local pos = _ktox_plain_find(s, delimiter, true)
    if pos == nil then
        if missingDelimiterValue == nil then return s end
        return missingDelimiterValue
    end
    return replacement .. s:sub(pos)
end

-- regionMatches: `length` characters of s from thisOffset (0-based) against other from otherOffset. A region that
-- falls outside its string answers false, and a non-positive length inside both answers true, as Kotlin does.
function ktox_regionMatches(s, thisOffset, other, otherOffset, length, ignoreCase)
    if otherOffset < 0 or thisOffset < 0 or thisOffset > #s - length or otherOffset > #other - length then
        return false
    end
    if length <= 0 then return true end
    local a = s:sub(thisOffset + 1, thisOffset + length)
    local b = other:sub(otherOffset + 1, otherOffset + length)
    if ignoreCase then return string.lower(a) == string.lower(b) end
    return a == b
end

-- findAnyOf / findLastAnyOf: the first (or last) 0-based index at which any of `strings` occurs, paired with the
-- string that occurs there ({index, string}, a Pair), or nil. At one index the string listed first wins. startIndex
-- defaults to 0 (to the last index for findLastAnyOf); one needle compared case-sensitively takes Kotlin's own
-- indexOf / lastIndexOf path, whose clamping differs at the edges.
-- Assigns the local declared above ktox_split, which calls it.
function _ktox_find_any_of(s, strings, startIndex, ignoreCase, last)
    local count = #strings
    if not ignoreCase and count == 1 then
        local needle = strings[1]
        if last then
            local from = startIndex
            if from == nil then from = #s - 1 end
            if from < 0 then return nil end
            local limit = math.min(from, #s - #needle)
            if limit < 0 then return nil end
            -- An empty needle occurs at every index, so its last one is the limit itself. It must not reach the walk
            -- below: string.find clamps its start to the length, so an empty needle is found at the end forever.
            if #needle == 0 then return {limit, needle} end
            local found, pos = nil, 1
            while true do
                local start = s:find(needle, pos, true)
                if start == nil or start - 1 > limit then break end
                found, pos = start - 1, start + 1
            end
            if found == nil then return nil end
            return {found, needle}
        end
        local from = math.max(startIndex or 0, 0)
        if from > #s then from = #s end
        local start = s:find(needle, from + 1, true)
        if start == nil then return nil end
        return {start - 1, needle}
    end
    local function needleAt(index)
        for i = 1, count do
            local needle = strings[i]
            if ktox_regionMatches(needle, 0, s, index, #needle, ignoreCase) then return needle end
        end
        return nil
    end
    if last then
        local from = startIndex
        if from == nil or from > #s - 1 then from = #s - 1 end
        for index = from, 0, -1 do
            local hit = needleAt(index)
            if hit ~= nil then return {index, hit} end
        end
        return nil
    end
    for index = math.max(startIndex or 0, 0), #s do
        local hit = needleAt(index)
        if hit ~= nil then return {index, hit} end
    end
    return nil
end

function ktox_findAnyOf(s, strings, startIndex, ignoreCase)
    return _ktox_find_any_of(s, strings, startIndex, ignoreCase, false)
end

function ktox_findLastAnyOf(s, strings, startIndex, ignoreCase)
    return _ktox_find_any_of(s, strings, startIndex, ignoreCase, true)
end

-- commonPrefixWith: the longest prefix s and other share.
function ktox_commonPrefixWith(s, other)
    local shortest = math.min(#s, #other)
    local i = 0
    while i < shortest and s:sub(i + 1, i + 1) == other:sub(i + 1, i + 1) do
        i = i + 1
    end
    return s:sub(1, i)
end

-- commonSuffixWith: the longest suffix s and other share.
function ktox_commonSuffixWith(s, other)
    local shortest = math.min(#s, #other)
    local i = 0
    while i < shortest and s:sub(#s - i, #s - i) == other:sub(#other - i, #other - i) do
        i = i + 1
    end
    -- i == 0 gives sub(#s + 1), which lua answers as "" -- no separate empty case needed.
    return s:sub(#s - i + 1)
end

-- toCharArray: the string's characters as a 0-indexed-in-Kotlin list.
-- toCharArray: a String's characters, one-character strings each - or a COPY of a collection of chars
-- (`listOf('a', 'b').toCharArray()`), which reached the string leg and asked a table for `sub`.
function ktox_toCharArray(s)
    local r, n = {}, 0
    if type(s) == "table" then
        for i = 1, #s do n = n + 1; r[n] = s[i] end
        return r
    end
    for i = 1, #s do n = n + 1; r[n] = s:sub(i, i) end
    return r
end

-- toBoolean: Kotlin's String.toBoolean() is equals("true", ignoreCase = true) -- NOT lua
-- truthiness, under which every non-empty string including "false" is true.
function ktox_toBoolean(s)
    return type(s) == "string" and s:lower() == "true"
end

-- The digit class Kotlin's Int parser accepts for a given radix. Kotlin's own rule: the WHOLE
-- string, an optional sign, then one or more digits valid in that radix — no prefix, no fraction,
-- no exponent, no surrounding whitespace. `tonumber` accepts all four of those, which is why every
-- one of "1.5", "0x10", "1e3" and " 12" used to answer a NUMBER where Kotlin answers null.
local _KTOX_RADIX_DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz"

local function _ktox_radix_class(radix)
    if radix == nil or radix == 10 then return "%d" end
    if radix < 2 or radix > 36 then
        ktox_throw("IllegalArgumentException", "radix " .. tostring(radix) .. " was not in valid range 2..36")
    end
    local digits = _KTOX_RADIX_DIGITS:sub(1, radix)
    if radix <= 10 then return "[" .. digits .. "]" end
    return "[0-9a-" .. _KTOX_RADIX_DIGITS:sub(radix, radix) .. "A-" .. _KTOX_RADIX_DIGITS:sub(radix, radix):upper() .. "]"
end

-- Parses a STRING as a Kotlin Int, or nil when the string is not one. Shared by the throwing and
-- the OrNull spellings so the two contracts cannot drift apart.
local function _ktox_parse_int(s, radix, limit)
    if type(s) ~= "string" then return nil end
    local class = _ktox_radix_class(radix)
    if s:match("^[+-]?" .. class .. "+$") == nil then return nil end
    -- `tonumber(str, base)` rejects a SIGN outright in 5.1 (`tonumber("-ff", 16)` is nil), so the
    -- sign is stripped here and re-applied. Kotlin accepts a leading `+` as well as `-`.
    local sign, digits = 1, s
    local first = s:sub(1, 1)
    if first == "-" then sign, digits = -1, s:sub(2)
    elseif first == "+" then digits = s:sub(2) end
    local n = tonumber(digits, radix or 10)
    if n == nil then return nil end
    n = sign * n
    -- Kotlin's Int parser answers null on OVERFLOW; the old body had no range test at all. A Long parse passes
    -- its own limit: 2^53 - 1, the last integer a lua number holds exactly.
    local hi = limit or 2147483647
    if n > hi or n < -hi - 1 then return nil end
    return n
end

-- toInt / toLong: Kotlin's `String.toInt(radix)` AND `Number.toInt()`. One helper, two receiver
-- kinds, because the emitters cannot always tell them apart — and the NUMERIC half was the silent
-- one: `math.floor` FLOORS where Kotlin TRUNCATES TOWARD ZERO, so `(-3.7).toInt()` answered -4
-- instead of -3. Only the negative half was wrong, so every positive test passed and it shipped.
function ktox_toInt(v, radix)
    if type(v) == "number" then
        if v ~= v then return 0 end                       -- Kotlin: NaN.toInt() == 0
        if v >= 2147483647 then return 2147483647 end     -- Kotlin SATURATES, it does not wrap
        if v <= -2147483648 then return -2147483648 end
        return v >= 0 and math.floor(v) or math.ceil(v)
    end
    local n = _ktox_parse_int(v, radix)
    if n == nil then
        ktox_throw("NumberFormatException", "For input string: \"" .. tostring(v) .. "\"")
    end
    return n
end

-- toString(radix) on an integral number: digits 0-9a-z, a leading minus, radix 2..36 or IllegalArgumentException.
function ktox_intToString(v, radix)
    if radix < 2 or radix > 36 then
        ktox_throw("IllegalArgumentException", "radix " .. tostring(radix) .. " was not in valid range 2..36")
    end
    if v == 0 then return "0" end
    local negative = v < 0
    if negative then v = -v end
    local digits = "0123456789abcdefghijklmnopqrstuvwxyz"
    local out = {}
    while v > 0 do
        local d = v % radix
        table.insert(out, 1, digits:sub(d + 1, d + 1))
        v = (v - d) / radix
    end
    return (negative and "-" or "") .. table.concat(out)
end

-- toLong: Kotlin's `String.toLong(radix)` AND `Number.toLong()`. An ALIAS of ktox_toInt until 2026-09-26, so
-- `1e10.toLong()` SATURATED at the Int bound (2147483647, silently) and "3000000000".toLong() threw. The numeric
-- half truncates toward zero and saturates at Long's bounds (held as 2^63 in a lua number); the parse answers up
-- to 2^53 - 1, the last integer a double holds exactly (docs/known-limitations.md, the Long).
function ktox_toLong(v, radix)
    if type(v) == "number" then
        if v ~= v then return 0 end
        if v >= 9223372036854775807 then return 9223372036854775807 end
        if v <= -9223372036854775808 then return -9223372036854775808 end
        return v >= 0 and math.floor(v) or math.ceil(v)
    end
    local n = _ktox_parse_int(v, radix, 9007199254740991)
    if n == nil then
        ktox_throw("NumberFormatException", "For input string: \"" .. tostring(v) .. "\"")
    end
    return n
end

-- toIntOrNull / toLongOrNull: the same parse, answering nil instead of throwing.
function ktox_toIntOrNull(v, radix)
    if type(v) == "number" then return ktox_toInt(v) end
    return _ktox_parse_int(v, radix)
end
function ktox_toLongOrNull(v, radix)
    if type(v) == "number" then return ktox_toLong(v) end
    return _ktox_parse_int(v, radix, 9007199254740991)
end

-- The text java.lang.Double.parseDouble reads, which is Kotlin's toDouble on the JVM: every character up to the
-- space around the number is skipped; NaN and Infinity are numbers, signed or not; a decimal number may end in a type
-- letter (f, F, d, D); a hexadecimal one needs its binary exponent (0x1.8p1). `tonumber` reads hex without an
-- exponent ("0x10" -> 16) and none of the rest, so " 1.5 ", "NaN" and "1.5f" threw where Kotlin answers a number.
-- Answers the number, or nil and the text the JVM's message names (the trimmed text, which may be none at all).
local function _ktox_read_double(s)
    local t = s:gsub("^[%z\1- ]+", ""):gsub("[%z\1- ]+$", "")
    local sign, body = t:match("^([+-]?)(.*)$")
    local v
    if body == "NaN" then
        v = 0 / 0
    elseif body == "Infinity" then
        v = math.huge
    else
        local number = body:match("^(.-)[fFdD]?$")
        if number:match("^%d+%.?%d*[eE][+-]?%d+$") or number:match("^%d+%.?%d*$") or
            number:match("^%.%d+[eE][+-]?%d+$") or number:match("^%.%d+$") then
            v = tonumber(number)
        else
            local whole, fraction, exponent = number:match("^0[xX](%x*)%.?(%x*)[pP]([+-]?%d+)$")
            if whole == nil or (whole == "" and fraction == "") then return nil, t end
            v = 0
            for digit in (whole .. fraction):gmatch("%x") do v = v * 16 + tonumber(digit, 16) end
            v = v * 2 ^ (tonumber(exponent) - 4 * #fraction)
        end
    end
    if sign == "-" then return -v end
    return v
end

local function _ktox_parse_double(s)
    if type(s) == "number" then return s end
    if type(s) ~= "string" then return nil end
    return (_ktox_read_double(s))
end

-- toDouble / toFloat: the number the text is, else the JVM's NumberFormatException with the JVM's message. A Float is
-- the Double rounded to a Float's precision, as Float.parseFloat answers it.
function ktox_toDouble(v)
    if type(v) == "number" then return v end
    local n, text = _ktox_read_double(v)
    if n == nil then
        ktox_throw("NumberFormatException", text == "" and "empty String" or "For input string: \"" .. text .. "\"")
    end
    return n
end
function ktox_toFloat(v)
    return ktox_fround(ktox_toDouble(v))
end

-- toDoubleOrNull / toFloatOrNull: the same reading, answering nil instead of throwing.
function ktox_toDoubleOrNull(v)
    return _ktox_parse_double(v)
end
function ktox_toFloatOrNull(v)
    local n = _ktox_parse_double(v)
    if n == nil then return nil end
    return ktox_fround(n)
end

-- isBlank: returns true if s is empty or contains only whitespace.
function ktox_isBlank(s)
    return s:match("^%s*$") ~= nil
end

-- isNotBlank: returns true if s contains at least one non-whitespace character.
function ktox_isNotBlank(s)
    return s:match("^%s*$") == nil
end

-- isNullOrBlank: returns true if s is nil, empty, or contains only whitespace.
function ktox_isNullOrBlank(s)
    if s == nil then return true end
    return s:match("^%s*$") ~= nil
end

-- format: formats the string as a printf-style format string.
-- Kotlin's `"...".format(args)` / `String.format(f, args)`: Java's Formatter, the part of its spec a program spells by
-- hand. `%[index$][flags][width][.precision]conversion` - flags `-#+ 0,(`, conversions b B s S c C d o x X e E f g
-- G h H % n. Rounding is Java's HALF_UP on the value's exact decimal expansion (the C library's is half-even), so
-- the digits are taken with twenty extra places and rounded by hand. A `d` on a non-integer, a missing argument and
-- an unknown conversion throw IllegalArgumentException (Java's IllegalFormat family extends it). This used to hand
-- the spec to string.format, whose `%s` of a boolean is an error and whose `%d` of a Long is not one.
local function ktox_format_pad(text, flags, width)
    if width < 0 or #text >= width then return text end
    local fill = string.rep(" ", width - #text)
    if flags:find("-", 1, true) then return text .. fill end
    return fill .. text
end

local function ktox_format_group(digits)
    local out, n = {}, #digits
    for i = 1, n do
        if i > 1 and (n - i + 1) % 3 == 0 then out[#out + 1] = "," end
        out[#out + 1] = digits:sub(i, i)
    end
    return table.concat(out)
end

-- A signed number's text: `body` the digits (a decimal point and fraction included), `intDigits` its integer part.
local function ktox_format_number(negative, body, flags, width, intDigits)
    if intDigits ~= nil and flags:find(",", 1, true) then
        body = ktox_format_group(intDigits) .. body:sub(#intDigits + 1)
    end
    local sign, tail = "", ""
    if negative then
        if flags:find("(", 1, true) then sign, tail = "(", ")" else sign = "-" end
    elseif flags:find("+", 1, true) then
        sign = "+"
    elseif flags:find(" ", 1, true) then
        sign = " "
    end
    if flags:find("0", 1, true) and width > #sign + #body + #tail then
        body = string.rep("0", width - #sign - #body - #tail) .. body
    end
    return ktox_format_pad(sign .. body .. tail, flags, width)
end

-- The SHORTEST decimal spelling of a non-negative finite double, as its significant digits and the position of the
-- decimal point among them (`pointPos` digits precede it: 0.00125 is "125" at -2). Java's Formatter rounds THESE
-- digits half-up (2.675 prints "2.68" where the C library's exact expansion gives "2.67"), and tostring spells them
-- in every lua (the shortest form under LuaJ, fourteen significant digits under lua 5.1).
local function ktox_format_digits(abs)
    if abs == 0 then return "0", 1 end
    local text = tostring(abs)
    local mantissa, exponent = text:match("^([%d%.]+)[eE]([-+]?%d+)$")
    if mantissa == nil then mantissa, exponent = text, "0" end
    local int, frac = mantissa:match("^(%d*)%.?(%d*)$")
    local digits = int .. frac
    local pointPos = #int + tonumber(exponent)
    local lead = digits:match("^0*")
    digits = digits:sub(#lead + 1)
    pointPos = pointPos - #lead
    digits = digits:gsub("0+$", "")
    if digits == "" then return "0", 1 end
    return digits, pointPos
end

-- Keeps the first `keep` significant digits, rounding HALF_UP on the next; a carry out of the first digit adds one
-- and moves the point. Answers the digits kept (possibly none) and the point position.
local function ktox_format_keep(digits, pointPos, keep)
    if keep < 0 then return "", pointPos end
    if keep >= #digits then return digits, pointPos end
    local kept = digits:sub(1, keep)
    if digits:sub(keep + 1, keep + 1) >= "5" then
        local i, carry, out = #kept, true, {}
        while i >= 1 and carry do
            local d = kept:byte(i) - 48 + 1
            if d == 10 then out[i] = "0" else out[i] = string.char(48 + d); carry = false end
            i = i - 1
        end
        kept = kept:sub(1, i) .. table.concat(out, "", i + 1, #kept)
        if carry then kept = "1" .. kept; pointPos = pointPos + 1 end
    end
    return kept, pointPos
end

-- Fixed notation with p decimals.
local function ktox_format_fixed(abs, p)
    local digits, pointPos = ktox_format_digits(abs)
    digits, pointPos = ktox_format_keep(digits, pointPos, pointPos + p)
    local int, frac
    if pointPos <= 0 then
        int = "0"
        frac = string.rep("0", -pointPos) .. digits
    else
        int = digits:sub(1, pointPos) .. string.rep("0", math.max(0, pointPos - #digits))
        frac = digits:sub(pointPos + 1)
    end
    frac = (frac .. string.rep("0", p)):sub(1, p)
    if p == 0 then return int end
    return int .. "." .. frac
end

-- Scientific notation with p decimals: d.ddd e+xx.
local function ktox_format_exp(abs, p, upper)
    local digits, pointPos = ktox_format_digits(abs)
    digits, pointPos = ktox_format_keep(digits, pointPos, p + 1)
    digits = digits .. string.rep("0", p + 1 - #digits)
    local exponent = abs == 0 and 0 or pointPos - 1
    local text = digits:sub(1, 1)
    if p > 0 then text = text .. "." .. digits:sub(2, p + 1) end
    local ed = tostring(math.abs(exponent))
    if #ed < 2 then ed = "0" .. ed end
    return text .. (upper and "E" or "e") .. (exponent < 0 and "-" or "+") .. ed
end

-- An integer-valued double's digits, exactly (the host's `%.0f` is not to be trusted: LuaJ's answers "42.0").
local function ktox_format_int_digits(n)
    if n == 0 then return "0" end
    local out = {}
    while n > 0 do
        local d = n % 10
        out[#out + 1] = string.char(48 + d)
        n = (n - d) / 10
    end
    return string.reverse(table.concat(out))
end

local function ktox_format_radix(n, radix)
    if n == 0 then return "0" end
    local out = {}
    while n > 0 do
        local d = n % radix
        out[#out + 1] = string.sub("0123456789abcdef", d + 1, d + 1)
        n = (n - d) / radix
    end
    return string.reverse(table.concat(out))
end

local function ktox_format_mismatch(conv, v)
    local kind = v == nil and "null" or type(v)
    return ktox_exception("IllegalArgumentException", conv .. " != " .. kind, {RuntimeException = true, Exception = true, Throwable = true})
end

local function ktox_format_one(v, flags, width, precision, conv, spec)
    local lower = conv:lower()
    local upper = conv ~= lower
    local text
    local isNumber = type(v) == "number"
    local isInteger = isNumber and v == math.floor(v) and v ~= math.huge and v ~= -math.huge
    if lower == "b" then
        if v == nil then text = "false" elseif type(v) == "boolean" then text = tostring(v) else text = "true" end
        if precision >= 0 then text = text:sub(1, precision) end
        text = ktox_format_pad(text, flags, width)
    elseif lower == "h" then
        if v == nil then
            text = "null"
        else
            local h = ktox_hashCode(v)
            if h < 0 then h = h + 4294967296 end
            text = ktox_format_radix(h, 16)
        end
        if precision >= 0 then text = text:sub(1, precision) end
        text = ktox_format_pad(text, flags, width)
    elseif lower == "s" then
        if v == nil then text = "null" else text = ktox_tostring(v) end
        if precision >= 0 then text = text:sub(1, precision) end
        text = ktox_format_pad(text, flags, width)
    elseif lower == "c" then
        if v == nil then
            text = "null"
        elseif isInteger then
            text = string.char(v)
        elseif type(v) == "string" and #v == 1 then
            text = v
        else
            error(ktox_format_mismatch(conv, v), 0)
        end
        text = ktox_format_pad(text, flags, width)
    elseif lower == "d" then
        if not isInteger then error(ktox_format_mismatch(conv, v), 0) end
        local digits = ktox_format_int_digits(math.abs(v))
        text = ktox_format_number(v < 0, digits, flags, width, digits)
    elseif lower == "o" or lower == "x" then
        if not isInteger then error(ktox_format_mismatch(conv, v), 0) end
        local radix = lower == "x" and 16 or 8
        local digits
        if v >= 0 then
            digits = ktox_format_radix(v, radix)
        elseif v >= -2147483648 then
            -- An Int: its 32-bit two's complement.
            digits = ktox_format_radix(v + 4294967296, radix)
        elseif radix == 16 then
            local hi = math.floor(v / 4294967296)
            local lo = v - hi * 4294967296
            if hi < 0 then hi = hi + 4294967296 end
            local loHex = ktox_format_radix(lo, 16)
            digits = ktox_format_radix(hi, 16) .. string.rep("0", 8 - #loHex) .. loHex
        else
            error(ktox_exception("IllegalArgumentException", "%o of a negative Long is not answered here", {RuntimeException = true, Exception = true, Throwable = true}), 0)
        end
        local prefix = ""
        if flags:find("#", 1, true) then prefix = radix == 16 and "0x" or "0" end
        if flags:find("0", 1, true) and width > #prefix + #digits then
            digits = string.rep("0", width - #prefix - #digits) .. digits
        end
        text = ktox_format_pad(prefix .. digits, flags, width)
    elseif lower == "f" or lower == "e" or lower == "g" then
        if not isNumber then error(ktox_format_mismatch(conv, v), 0) end
        if v ~= v then
            text = ktox_format_pad("NaN", flags, width)
        elseif v == math.huge or v == -math.huge then
            local inf
            if v > 0 then
                inf = flags:find("+", 1, true) and "+Infinity" or "Infinity"
            else
                inf = flags:find("(", 1, true) and "(Infinity)" or "-Infinity"
            end
            text = ktox_format_pad(inf, flags, width)
        else
            local negative = v < 0 or (v == 0 and 1 / v < 0)
            local abs = math.abs(v)
            if lower == "f" then
                local body = ktox_format_fixed(abs, precision < 0 and 6 or precision)
                text = ktox_format_number(negative, body, flags, width, body:match("^(%d+)"))
            elseif lower == "e" then
                local body = ktox_format_exp(abs, precision < 0 and 6 or precision, upper)
                text = ktox_format_number(negative, body, flags, width, nil)
            else
                -- %g: p significant digits; the ROUNDED magnitude decides between the two notations.
                local p = precision < 0 and 6 or (precision == 0 and 1 or precision)
                local digits, pointPos = ktox_format_digits(abs)
                local _, rounded = ktox_format_keep(digits, pointPos, p)
                local exponent = abs == 0 and 0 or rounded - 1
                if exponent >= -4 and exponent < p then
                    local body = ktox_format_fixed(abs, math.max(0, p - 1 - exponent))
                    text = ktox_format_number(negative, body, flags, width, body:match("^(%d+)"))
                else
                    text = ktox_format_number(negative, ktox_format_exp(abs, p - 1, upper), flags, width, nil)
                end
            end
        end
    else
        error(ktox_exception("IllegalArgumentException", "Conversion = '" .. conv .. "'", {RuntimeException = true, Exception = true, Throwable = true}), 0)
    end
    if upper then return text:upper() end
    return text
end

function ktox_format(fmt, ...)
    local args = {...}
    local argCount = select("#", ...)
    local out, i, nextArg, n = {}, 1, 1, #fmt
    while i <= n do
        local c = fmt:sub(i, i)
        if c ~= "%" then
            local j = fmt:find("%", i, true) or (n + 1)
            out[#out + 1] = fmt:sub(i, j - 1)
            i = j
        else
            local _, indexEnd, index = fmt:find("^%%(%d+)%$", i)
            local s, e, flags, width, precision, conv = fmt:find("^([-#+ 0,(]*)(%d*)(%.?%d*)([%a%%])", indexEnd and (indexEnd + 1) or (i + 1))
            if s == nil then
                error(ktox_exception("IllegalArgumentException", "Unknown format specifier at " .. i .. " in '" .. fmt .. "'", {RuntimeException = true, Exception = true, Throwable = true}), 0)
            end
            local spec = fmt:sub(i, e)
            i = e + 1
            if conv == "%" then
                out[#out + 1] = ktox_format_pad("%", flags, width == "" and -1 or tonumber(width))
            elseif conv == "n" then
                out[#out + 1] = "\n"
            else
                local argIndex
                if index ~= nil then
                    argIndex = tonumber(index)
                else
                    argIndex = nextArg
                    nextArg = nextArg + 1
                end
                if argIndex > argCount then
                    error(ktox_exception("IllegalArgumentException", "Format specifier '" .. spec .. "'", {RuntimeException = true, Exception = true, Throwable = true}), 0)
                end
                out[#out + 1] = ktox_format_one(
                    args[argIndex], flags, width == "" and -1 or tonumber(width),
                    precision == "" and -1 or tonumber(precision:sub(2)), conv, spec)
            end
        end
    end
    return table.concat(out)
end

-- ---------------------------------------------------------------------------
-- The rest of the String surface, and the Char surface (KTOX-ISSUES #235)
--
-- Fifteen names were REGISTERED in core's STRING_FUNCTIONS and defined NOWHERE here, so the emitter
-- routed to `ktox_<name>` and called a nil global — while `isKtoxLibFunction` answered "registered"
-- and thereby exempted every one of them from the unlowered-member guard that exists to catch exactly
-- that. pocket2 shipped a `ktox_replaceFirstChar` call into its addon tree on the strength of it.
-- ---------------------------------------------------------------------------

-- A Char is a ONE-CHARACTER STRING in this target: it has no methods, no `.code`, and indexing a
-- literal (`'a'.code`) is not even valid lua. Every Char member is a helper for that reason.
--
-- The classification predicates are ASCII: lua 5.1 has no Unicode tables at all and `%a` is byte-wise.
-- Above U+007F they FAIL LOUDLY rather than answer false — a wrong `isLetter` is a silent data bug,
-- and the JS twin (which can ask a Unicode-aware regex) is correct there, so answering false would
-- also mean the two targets disagreeing.
local function _ktox_char_byte(c)
    local b = string.byte(c, 1)
    if b == nil then
        error("ktox: a Char member on an EMPTY string — a Kotlin Char is always exactly one character")
    end
    return b
end

local function _ktox_ascii_char(c, member)
    local b = _ktox_char_byte(c)
    if b > 127 then
        error(
            "ktox: Char." .. member .. " is ASCII-only in the lua target (got byte " .. b ..
                ") — lua 5.1 carries no Unicode tables, and answering false for a character it cannot " ..
                "classify would be a silent wrong answer AND disagree with the JS target"
        )
    end
    return b
end

-- code: the Char's code point. Read as a FIELD (`c.code`) this was nil in every lua build.
function ktox_charCode(c)
    return _ktox_char_byte(c)
end

-- Char.toChar() is the identity; Int.toChar() is the character AT that code point.
function ktox_charFromCode(v)
    if type(v) == "number" then return string.char(v) end
    return v
end

function ktox_uppercaseChar(c)
    return string.upper(c)
end

function ktox_lowercaseChar(c)
    return string.lower(c)
end

function ktox_isDigit(c)
    local b = _ktox_ascii_char(c, "isDigit")
    return b >= 48 and b <= 57
end

function ktox_isLetter(c)
    local b = _ktox_ascii_char(c, "isLetter")
    return (b >= 65 and b <= 90) or (b >= 97 and b <= 122)
end

function ktox_isLetterOrDigit(c)
    local b = _ktox_ascii_char(c, "isLetterOrDigit")
    return (b >= 48 and b <= 57) or (b >= 65 and b <= 90) or (b >= 97 and b <= 122)
end

function ktox_isWhitespace(c)
    local b = _ktox_ascii_char(c, "isWhitespace")
    return b == 32 or (b >= 9 and b <= 13)
end

function ktox_isUpperCase(c)
    local b = _ktox_ascii_char(c, "isUpperCase")
    return b >= 65 and b <= 90
end

function ktox_isLowerCase(c)
    local b = _ktox_ascii_char(c, "isLowerCase")
    return b >= 97 and b <= 122
end

-- digitToInt honours a radix and THROWS on a non-digit; `byte - 48` would answer 17 for 'A'.
local function _ktox_digit_value(c, radix)
    local b = _ktox_char_byte(c)
    local v = nil
    if b >= 48 and b <= 57 then v = b - 48
    elseif b >= 97 and b <= 122 then v = b - 87
    elseif b >= 65 and b <= 90 then v = b - 55 end
    if v == nil or v >= (radix or 10) then return nil end
    return v
end

function ktox_digitToInt(c, radix)
    local v = _ktox_digit_value(c, radix)
    if v == nil then
        ktox_throw("IllegalArgumentException", "Char " .. tostring(c) .. " is not a digit")
    end
    return v
end

function ktox_digitToIntOrNull(c, radix)
    return _ktox_digit_value(c, radix)
end

-- Int.digitToChar: the digit VALUE's character, which is not tostring(n) above 9.
function ktox_digitToChar(n, radix)
    local r = radix or 10
    if n < 0 or n >= r then
        ktox_throw("IllegalArgumentException", tostring(n) .. " is not a digit in radix " .. r)
    end
    if n < 10 then return string.char(48 + n) end
    return string.char(55 + n)
end

-- equals / compareTo: methods on a Kotlin String, operators in lua. compareTo answers the DIFFERENCE
-- of the first differing characters (or of the lengths) — the sign alone is not the contract, since a
-- comparator built on it may use the magnitude.
function ktox_equals(s, other, ignoreCase)
    if ignoreCase and type(s) == "string" and type(other) == "string" then
        return string.lower(s) == string.lower(other)
    end
    return s == other
end

function ktox_compareTo(s, other, ignoreCase)
    local a, b = s, other
    if ignoreCase then a, b = string.lower(a), string.lower(b) end
    local m = math.min(#a, #b)
    for i = 1, m do
        local ca, cb = string.byte(a, i), string.byte(b, i)
        if ca ~= cb then return ca - cb end
    end
    return #a - #b
end

-- subSequence: a Kotlin CharSequence IS a lua string here, so this is a substring.
function ktox_subSequence(s, startIndex, endIndex)
    return s:sub(startIndex + 1, endIndex)
end

-- prependIndent: the indent in front of every line that is not blank. A blank line shorter than the indent is the
-- indent, and any other blank line is left as it is.
function ktox_prependIndent(s, indent)
    if indent == nil then indent = "    " end
    local out = {}
    for _, line in ipairs(ktox_lines(s)) do
        if line:match("%S") ~= nil then
            out[#out + 1] = indent .. line
        elseif #line < #indent then
            out[#out + 1] = indent
        else
            out[#out + 1] = line
        end
    end
    return table.concat(out, "\n")
end

-- replaceIndent: the indent common to the lines that are not blank is cut from EVERY line, the new indent goes in
-- front of each, and the first and the last line are dropped when blank (those two only).
function ktox_replaceIndent(s, newIndent)
    if newIndent == nil then newIndent = "" end
    local lines = ktox_lines(s)
    local common = nil
    for _, line in ipairs(lines) do
        if line:match("%S") then
            local width = #(line:match("^%s*"))
            if common == nil or width < common then common = width end
        end
    end
    common = common or 0
    local out = {}
    local last = #lines
    for index, line in ipairs(lines) do
        if not ((index == 1 or index == last) and line:match("%S") == nil) then
            out[#out + 1] = newIndent .. line:sub(common + 1)
        end
    end
    return table.concat(out, "\n")
end

-- ifBlank: the LAMBDA's value for a blank receiver. Its lambda takes no argument, which is why the
-- collection `ifEmpty` cannot stand in for it.
function ktox_ifBlank(s, default)
    if s == nil or s:match("%S") == nil then return default() end
    return s
end

-- replaceRange / removeRange: the two-Int splice. Both were in no registry at all, so neither reached
-- a lowering nor a reject guard.
function ktox_replaceRange(s, startIndex, endIndex, replacement)
    return s:sub(1, startIndex) .. (replacement or "") .. s:sub(endIndex + 1)
end

function ktox_removeRange(s, startIndex, endIndex)
    return s:sub(1, startIndex) .. s:sub(endIndex + 1)
end

-- replaceFirstChar: the lambda over the FIRST character, receiver unchanged when empty. LIVE IN
-- POCKET2 — AbilityKVUtil.lua calls this, and until now nothing defined it.
function ktox_replaceFirstChar(s, transform)
    if s == nil or #s == 0 then return s end
    return transform(s:sub(1, 1)) .. s:sub(2)
end

-- indexOfAny / lastIndexOfAny: the first (or last) position at which ANY needle occurs — not the
-- first needle's position, which a fold over indexOf would give.
-- Kotlin defines both as findAnyOf's (or findLastAnyOf's) index, or -1, so they share its clamping, its answers for an
-- empty needle, and its ignoreCase. The CharArray overloads give the same answers: a one-character needle cannot match
-- past the last index.
local function _ktox_index_of_any(s, needles, startIndex, ignoreCase, last)
    local list = needles
    if type(needles) == "string" then list = { needles } end
    local hit = _ktox_find_any_of(s, list, startIndex, ignoreCase, last)
    if hit == nil then return -1 end
    return hit[1]
end

function ktox_indexOfAny(s, needles, startIndex, ignoreCase)
    return _ktox_index_of_any(s, needles, startIndex, ignoreCase, false)
end

function ktox_lastIndexOfAny(s, needles, startIndex, ignoreCase)
    return _ktox_index_of_any(s, needles, startIndex, ignoreCase, true)
end

-- The strict Boolean parser: exactly "true" or "false", no case folding. The lenient `toBoolean` is a
-- different function answering a different value.
function ktox_toBooleanStrictOrNull(s)
    if s == "true" then return true end
    if s == "false" then return false end
    return nil
end

function ktox_toBooleanStrict(s)
    local v = ktox_toBooleanStrictOrNull(s)
    if v == nil then
        ktox_throw("IllegalArgumentException", "The string doesn't represent a Boolean value: " .. tostring(s))
    end
    return v
end

-- toByteOrNull / toShortOrNull: the Int parse, range-checked to the narrower type.
function ktox_toByteOrNull(s, radix)
    local n = ktox_toIntOrNull(s, radix)
    if n == nil or n > 127 or n < -128 then return nil end
    return n
end

function ktox_toShortOrNull(s, radix)
    local n = ktox_toIntOrNull(s, radix)
    if n == nil or n > 32767 or n < -32768 then return nil end
    return n
end

-- concatToString: a CharArray back to its string.
function ktox_concatToString(chars)
    if type(chars) == "string" then return chars end
    return table.concat(chars)
end

-- The pattern-based twins of replaceFirst / split / contains.
--
-- All three used to reach a helper meant for PLAIN text, and each was silently wrong rather than
-- broken: `replaceFirst(Regex, …)` shared ktox_replaceRegex with `replace` and so replaced EVERY
-- match, `split(Regex)` reached the plain-delimiter split and so never split at all, and
-- `contains(Regex)` reached a plain `find`, right only when the pattern is literal text.
--
-- These are lua PATTERNS, not regex: `%` is the escape, there is no alternation, and `\d` matches a
-- literal d. That is the lua target's standing Regex divergence.
function ktox_replaceFirstRegex(s, pattern, replacement)
    if type(pattern) == "table" and pattern.replaceFirst then return pattern:replaceFirst(s, replacement) end
    local escaped_repl = replacement:gsub("%%", "%%%%")
    return (s:gsub(pattern, escaped_repl, 1))
end

function ktox_splitRegex(s, pattern, limit)
    if type(pattern) == "table" and pattern.split then return pattern:split(s, limit) end
    local r, n = {}, 0
    local at = 1
    while true do
        local found_start, found_end = s:find(pattern, at)
        -- A zero-width match would not advance; treat it as no match rather than loop forever.
        if found_start == nil or found_end < found_start then
            n = n + 1; r[n] = s:sub(at)
            return r
        end
        n = n + 1; r[n] = s:sub(at, found_start - 1)
        at = found_end + 1
    end
end

function ktox_containsRegex(s, pattern)
    if type(pattern) == "table" and pattern.containsMatchIn then return pattern:containsMatchIn(s) end
    return s:find(pattern) ~= nil
end

-- =====================================================================================================================
-- Kotlin's Regex: a backtracking regular-expression engine of ktox-lib's own. Lua's patterns are not regex (no
-- alternation, no `{n,m}`, `%` escapes, `\d` a literal d), so a Kotlin pattern needs an engine that reads Kotlin's
-- (Java's) syntax: literals and escapes, `.`, classes `[a-z]` `[^…]` with `\d \w \s` inside, `\d \D \w \W \s \S`,
-- `\b \B`, `^ $`, groups `( )` `(?: )` `(?<name> )`, backreferences `\1`, alternation `|`, quantifiers `* + ?`
-- `{n} {n,} {n,m}` and their lazy forms. Options: i (IGNORE_CASE), m (MULTILINE), s (DOT_MATCHES_ALL), L (LITERAL).
-- A MatchResult carries value, range, groupValues, groups (by number and by name) and next().
local KtoxRegex = {}
KtoxRegex.__index = KtoxRegex
KtoxRegex.__tostring = function(r) return r.pattern end

local function regexError(pattern, msg, at)
    error(ktox_exception("IllegalArgumentException", "regex /" .. pattern .. "/: " .. msg .. " at " .. tostring(at),
        {RuntimeException = true, Exception = true, Throwable = true}))
end

local function regexClassEscape(c)
    if c == "d" then return function(ch) return ch:match("%d") ~= nil end
    elseif c == "D" then return function(ch) return ch:match("%d") == nil end
    elseif c == "w" then return function(ch) return ch:match("[%w_]") ~= nil end
    elseif c == "W" then return function(ch) return ch:match("[%w_]") == nil end
    elseif c == "s" then return function(ch) return ch:match("%s") ~= nil end
    elseif c == "S" then return function(ch) return ch:match("%s") == nil end
    end
    return nil
end

local function regexEscapeChar(c)
    if c == "n" then return "\n" elseif c == "t" then return "\t" elseif c == "r" then return "\r"
    elseif c == "f" then return "\f" elseif c == "0" then return "\0" end
    return c
end

local function regexParse(pattern, flags)
    local pos = 1
    local ngroups = 0
    local names = {}
    local function peek() return pattern:sub(pos, pos) end
    local function take() local c = pattern:sub(pos, pos); pos = pos + 1; return c end
    local parseAlt

    local function parseSet()
        local negate = false
        if peek() == "^" then negate = true; take() end
        local items = {}
        local first = true
        while true do
            local c = take()
            if c == "" then regexError(pattern, "unterminated character class", pos) end
            if c == "]" and not first then break end
            first = false
            local item = nil
            if c == "\\" then
                local e = take()
                local pred = regexClassEscape(e)
                if pred then item = pred else c = regexEscapeChar(e) end
            end
            if item == nil then
                if peek() == "-" and pattern:sub(pos + 1, pos + 1) ~= "]" and pattern:sub(pos + 1, pos + 1) ~= "" then
                    take()
                    local hi = take()
                    if hi == "\\" then hi = regexEscapeChar(take()) end
                    item = {c, hi}
                else
                    item = {c, c}
                end
            end
            items[#items + 1] = item
        end
        return {kind = "set", items = items, negate = negate}
    end

    local function parseAtom()
        local c = peek()
        if c == "(" then
            take()
            local index, name = nil, nil
            if peek() == "?" then
                take()
                local k = take()
                if k == ":" then
                elseif k == "<" then
                    local n = ""
                    while peek() ~= ">" do
                        if peek() == "" then regexError(pattern, "unterminated group name", pos) end
                        n = n .. take()
                    end
                    take()
                    ngroups = ngroups + 1; index = ngroups; name = n; names[n] = index
                else
                    regexError(pattern, "unsupported group construct (?" .. k, pos)
                end
            else
                ngroups = ngroups + 1; index = ngroups
            end
            local inner = parseAlt()
            if take() ~= ")" then regexError(pattern, "missing )", pos) end
            return {kind = "group", node = inner, index = index, name = name}
        elseif c == "[" then take(); return parseSet()
        elseif c == "." then take(); return {kind = "any"}
        elseif c == "^" then take(); return {kind = "bol"}
        elseif c == "$" then take(); return {kind = "eol"}
        elseif c == "\\" then
            take()
            local e = take()
            if e == "" then regexError(pattern, "trailing backslash", pos) end
            local pred = regexClassEscape(e)
            if pred then return {kind = "set", items = {pred}, negate = false} end
            if e == "b" then return {kind = "wordb", negate = false} end
            if e == "B" then return {kind = "wordb", negate = true} end
            if e == "A" then return {kind = "bos"} end
            if e == "z" or e == "Z" then return {kind = "eos"} end
            if e:match("%d") then return {kind = "backref", index = tonumber(e)} end
            return {kind = "char", c = regexEscapeChar(e)}
        elseif c == "" or c == "|" or c == ")" then
            return nil
        else
            take(); return {kind = "char", c = c}
        end
    end

    local function parseQuant(atom)
        local c = peek()
        local min, max
        if c == "*" then min, max = 0, math.huge; take()
        elseif c == "+" then min, max = 1, math.huge; take()
        elseif c == "?" then min, max = 0, 1; take()
        elseif c == "{" then
            local full = pattern:match("^{%d+,?%d*}", pos)
            if not full then return atom end
            local a, comma, b = pattern:match("^{(%d+)(,?)(%d*)}", pos)
            pos = pos + #full
            min = tonumber(a)
            if comma == "" then max = min elseif b == "" then max = math.huge else max = tonumber(b) end
        else
            return atom
        end
        local greedy = true
        if peek() == "?" then greedy = false; take() elseif peek() == "+" then take() end
        return {kind = "rep", node = atom, min = min, max = max, greedy = greedy}
    end

    local function parseSeq()
        local items = {}
        while true do
            local atom = parseAtom()
            if atom == nil then break end
            local k = atom.kind
            if k == "char" or k == "any" or k == "set" or k == "group" or k == "backref" then atom = parseQuant(atom) end
            items[#items + 1] = atom
        end
        return {kind = "seq", items = items}
    end

    parseAlt = function()
        local branches = {parseSeq()}
        while peek() == "|" do take(); branches[#branches + 1] = parseSeq() end
        if #branches == 1 then return branches[1] end
        return {kind = "alt", branches = branches}
    end

    local node
    if flags:find("L", 1, true) then
        local items = {}
        for i = 1, #pattern do items[i] = {kind = "char", c = pattern:sub(i, i)} end
        node = {kind = "seq", items = items}
    else
        node = parseAlt()
        if pos <= #pattern then regexError(pattern, "unexpected " .. peek(), pos) end
    end
    return node, ngroups, names
end

local function regexIsWord(ch) return ch ~= "" and ch:match("[%w_]") ~= nil end

-- The matcher: continuation-passing backtracking. `k(p)` continues at position p and answers the match end or nil;
-- `caps[i]` is group i's {start, end} while it holds.
local function regexMatch(node, s, i, caps, opts, k)
    local kind = node.kind
    if kind == "char" then
        local ch = s:sub(i, i)
        if ch == "" then return nil end
        if opts.ignoreCase then
            if ch:lower() ~= node.c:lower() then return nil end
        elseif ch ~= node.c then
            return nil
        end
        return k(i + 1)
    elseif kind == "any" then
        local ch = s:sub(i, i)
        if ch == "" then return nil end
        if not opts.dotAll and ch == "\n" then return nil end
        return k(i + 1)
    elseif kind == "set" then
        local ch = s:sub(i, i)
        if ch == "" then return nil end
        local hit = false
        for _, item in ipairs(node.items) do
            if type(item) == "function" then
                if item(ch) then hit = true; break end
            else
                local lo, hi = item[1], item[2]
                if ch >= lo and ch <= hi then hit = true; break end
                if opts.ignoreCase then
                    local l, u = ch:lower(), ch:upper()
                    if (l >= lo and l <= hi) or (u >= lo and u <= hi) then hit = true; break end
                end
            end
        end
        if hit == node.negate then return nil end
        return k(i + 1)
    elseif kind == "seq" then
        local items = node.items
        local function step(idx, p)
            if idx > #items then return k(p) end
            return regexMatch(items[idx], s, p, caps, opts, function(q) return step(idx + 1, q) end)
        end
        return step(1, i)
    elseif kind == "alt" then
        for _, br in ipairs(node.branches) do
            local r = regexMatch(br, s, i, caps, opts, k)
            if r then return r end
        end
        return nil
    elseif kind == "group" then
        local idx = node.index
        if idx == nil then return regexMatch(node.node, s, i, caps, opts, k) end
        local saved = caps[idx]
        local r = regexMatch(node.node, s, i, caps, opts, function(p)
            local prev = caps[idx]
            caps[idx] = {i, p - 1}
            local r2 = k(p)
            if r2 == nil then caps[idx] = prev end
            return r2
        end)
        if r == nil then caps[idx] = saved end
        return r
    elseif kind == "rep" then
        local min, max, greedy, inner = node.min, node.max, node.greedy, node.node
        local function try(count, p)
            if greedy then
                if count < max then
                    local r = regexMatch(inner, s, p, caps, opts, function(q)
                        if q == p and count >= min then return nil end
                        return try(count + 1, q)
                    end)
                    if r then return r end
                end
                if count >= min then return k(p) end
                return nil
            else
                if count >= min then
                    local r = k(p)
                    if r then return r end
                end
                if count < max then
                    return regexMatch(inner, s, p, caps, opts, function(q)
                        if q == p and count >= min then return nil end
                        return try(count + 1, q)
                    end)
                end
                return nil
            end
        end
        return try(0, i)
    elseif kind == "bol" then
        if i == 1 or (opts.multiline and s:sub(i - 1, i - 1) == "\n") then return k(i) end
        return nil
    elseif kind == "eol" then
        if i == #s + 1 or (opts.multiline and s:sub(i, i) == "\n") then return k(i) end
        return nil
    elseif kind == "bos" then
        if i == 1 then return k(i) end
        return nil
    elseif kind == "eos" then
        if i == #s + 1 then return k(i) end
        return nil
    elseif kind == "wordb" then
        local atBoundary = regexIsWord(s:sub(i - 1, i - 1)) ~= regexIsWord(s:sub(i, i))
        if atBoundary ~= node.negate then return k(i) end
        return nil
    elseif kind == "backref" then
        local c = caps[node.index]
        if not c then return nil end
        local text = s:sub(c[1], c[2])
        local candidate = s:sub(i, i + #text - 1)
        if opts.ignoreCase then
            if candidate:lower() ~= text:lower() then return nil end
        elseif candidate ~= text then
            return nil
        end
        return k(i + #text)
    end
    error("regex: unknown node " .. tostring(kind))
end

function ktox_Regex(pattern, flags)
    flags = flags or ""
    local node, ngroups, names = regexParse(pattern, flags)
    return setmetatable({
        pattern = pattern,
        options = flags,
        __node = node,
        __ngroups = ngroups,
        __names = names,
        __opts = {ignoreCase = flags:find("i", 1, true) ~= nil, multiline = flags:find("m", 1, true) ~= nil, dotAll = flags:find("s", 1, true) ~= nil},
    }, KtoxRegex)
end

local KtoxMatchResult = {}
KtoxMatchResult.__index = KtoxMatchResult

-- The match starting at 1-based `i` (nil when none), with its captures: {start, endInclusive, caps}.
local function regexMatchAt(self, s, i, entire)
    local caps = {}
    local e = regexMatch(self.__node, s, i, caps, self.__opts, function(p)
        if entire and p ~= #s + 1 then return nil end
        return p
    end)
    if e == nil then return nil end
    return i, e - 1, caps
end

local function regexResult(self, s, start, stop, caps)
    local groupValues = {s:sub(start, stop)}
    local groups = {[0] = {value = s:sub(start, stop), range = ktox_range(start - 1, stop - 1)}}
    for g = 1, self.__ngroups do
        local c = caps[g]
        if c then
            groupValues[g + 1] = s:sub(c[1], c[2])
            groups[g] = {value = s:sub(c[1], c[2]), range = ktox_range(c[1] - 1, c[2] - 1)}
        else
            groupValues[g + 1] = ""
            groups[g] = nil
        end
    end
    for name, g in pairs(self.__names) do groups[name] = groups[g] end
    return setmetatable({
        value = s:sub(start, stop),
        range = ktox_range(start - 1, stop - 1),
        groupValues = groupValues,
        groups = groups,
        __regex = self,
        __input = s,
        __end = stop,
        __empty = stop < start,
    }, KtoxMatchResult)
end

function KtoxRegex:__find(s, from)
    local i = from
    while i <= #s + 1 do
        local start, stop, caps = regexMatchAt(self, s, i, false)
        if start then return regexResult(self, s, start, stop, caps) end
        i = i + 1
    end
    return nil
end

-- find(input, startIndex): the first match at or after the (0-based) index, or nil.
function KtoxRegex:find(s, startIndex)
    startIndex = startIndex or 0
    if startIndex < 0 or startIndex > #s then
        ktox_throw("IndexOutOfBoundsException", "Start index out of bounds: " .. startIndex .. ", input length: " .. #s)
    end
    return self:__find(s, startIndex + 1)
end

function KtoxMatchResult:next()
    local from = self.__end + 1
    if self.__empty then from = from + 1 end
    if from > #self.__input + 1 then return nil end
    return self.__regex:__find(self.__input, from)
end

-- findAll(input, startIndex): every match, as a sequence.
function KtoxRegex:findAll(s, startIndex)
    local out, n = {}, 0
    local m = self:find(s, startIndex or 0)
    while m do
        n = n + 1; out[n] = m
        m = m:next()
    end
    return ktox_nativeSequence(function() return ktox_iterator(out) end)
end

function KtoxRegex:matchEntire(s)
    local start, stop, caps = regexMatchAt(self, s, 1, true)
    if start == nil then return nil end
    return regexResult(self, s, start, stop, caps)
end

function KtoxRegex:matches(s) return self:matchEntire(s) ~= nil end
function KtoxRegex:containsMatchIn(s) return self:__find(s, 1) ~= nil end

-- Kotlin's replacement syntax: `$1` / `${name}` a group, `\$` a literal dollar, `\\` a backslash.
local function regexExpand(m, replacement)
    local out, i, n = {}, 1, #replacement
    while i <= n do
        local c = replacement:sub(i, i)
        if c == "\\" and i < n then
            out[#out + 1] = replacement:sub(i + 1, i + 1); i = i + 2
        elseif c == "$" then
            local name = replacement:match("^%${([%w_]+)}", i)
            if name then
                local g = m.groups[name]
                out[#out + 1] = g and g.value or ""
                i = i + #name + 3
            else
                local digits = replacement:match("^%$(%d+)", i)
                if digits then
                    out[#out + 1] = m.groupValues[tonumber(digits) + 1] or ""
                    i = i + #digits + 1
                else
                    out[#out + 1] = c; i = i + 1
                end
            end
        else
            out[#out + 1] = c; i = i + 1
        end
    end
    return table.concat(out)
end

-- replace(input, replacement): every match, the replacement a string with `$1` groups or a function of the match.
function KtoxRegex:replace(s, replacement)
    local out, last, n = {}, 1, 0
    local m = self:__find(s, 1)
    while m do
        local start = m.__end - #m.value + 1
        out[#out + 1] = s:sub(last, start - 1)
        if type(replacement) == "function" then out[#out + 1] = tostring(replacement(m)) else out[#out + 1] = regexExpand(m, replacement) end
        last = m.__end + 1
        m = m:next()
    end
    out[#out + 1] = s:sub(last)
    return table.concat(out)
end

function KtoxRegex:replaceFirst(s, replacement)
    local m = self:__find(s, 1)
    if m == nil then return s end
    local start = m.__end - #m.value + 1
    local rendered
    if type(replacement) == "function" then rendered = tostring(replacement(m)) else rendered = regexExpand(m, replacement) end
    return s:sub(1, start - 1) .. rendered .. s:sub(m.__end + 1)
end

-- split(input, limit): the pieces between matches; a limit of n keeps at most n pieces, the last holding the rest.
function KtoxRegex:split(s, limit)
    limit = limit or 0
    local out, last, n = {}, 1, 0
    local m = self:__find(s, 1)
    while m do
        if not m.__empty then
            if limit > 0 and n == limit - 1 then break end
            local start = m.__end - #m.value + 1
            n = n + 1; out[n] = s:sub(last, start - 1)
            last = m.__end + 1
        end
        m = m:next()
    end
    n = n + 1; out[n] = s:sub(last)
    return out
end

function KtoxRegex:toString() return self.pattern end



--- Kotlin's `==` between two COLLECTIONS: their CONTENTS, not their identity.
---
--- A lua `==` on two tables is table identity, so two separately-built lists holding the same
--- values compared FALSE — the emitter routes a collection `==` here instead.
---
--- Ordered where the values are ordered (a list's element order is part of its value) and by key
--- where they are keyed (a map's is not). Recursive, because a list of lists is still a list.
--- Cycles are not defended against: a cyclic collection has no Kotlin equality either.
function ktox_deepEquals(a, b)
    if a == b then return true end
    if type(a) ~= "table" or type(b) ~= "table" then return false end
    -- Two SETS are equal by their members, in any order, and a set is equal to no list: the arrays say which they
    -- are (ktox_markSet). An array no set's function answered is compared as the list it is.
    local aIsSet, bIsSet = _ktox_sets[a] == true, _ktox_sets[b] == true
    if aIsSet or bIsSet then
        if not (aIsSet and bIsSet) then return false end
        return ktox_deepEqualsUnordered(a, b)
    end
    local aCount = 0
    for k, v in pairs(a) do
        aCount = aCount + 1
        local other = b[k]
        if other == nil and type(k) == "table" then
            -- A RECORD key is found by VALUE, the way Kotlin's Map equality finds it: the raw
            -- index above is identity for a table key and never consults __eq, so map == map
            -- with record keys answered false while the sets right beside it compared true.
            local bk = ktox_entryBy(b, k, ktox_deepEquals)
            if bk ~= nil then other = b[bk] end
        end
        if other == nil then return false end
        if v ~= other and not ktox_deepEquals(v, other) then return false end
    end
    local bCount = 0
    for _ in pairs(b) do bCount = bCount + 1 end
    return aCount == bCount
end

--- Kotlin's `==` between two SETS: their MEMBERS, in any order.
---
--- A set is an ARRAY here (see ktox_setOf), so ktox_deepEquals would compare it position by
--- position and call `setOf(1, 2)` different from `setOf(2, 1)`. Kotlin does not.
-- Kotlin's Pair and Triple are data classes: equal when their parts are, printed "(a, b)", read as first/second/
-- third. Each is the array {a, b} it always was here - index reads, destructuring and a map's entries read [1]/[2] -
-- under the type's own metatable, which is what a source data class gets: __ktox_eq (the comparer `==` and every
-- element comparison go through), equals, __eq for a raw `==` inside the runtime, __tostring, and the names.
ktox_Pair = {}
ktox_Pair.__ktox_class_name = "Pair"
ktox_Pair.__index = function(t, k)
    if k == "first" then return rawget(t, 1) end
    if k == "second" then return rawget(t, 2) end
    return ktox_Pair[k]
end
ktox_Pair.__ktox_eq = function(a, b)
    if rawequal(a, b) then return true end
    if type(a) ~= "table" or type(b) ~= "table" then return false end
    return ktox_deepEquals(a[1], b[1]) and ktox_deepEquals(a[2], b[2])
end
ktox_Pair.__eq = ktox_Pair.__ktox_eq
ktox_Pair.equals = function(a, b) return ktox_Pair.__ktox_eq(a, b) end
ktox_Pair.__tostring = function(p) return "(" .. ktox_tostring(p[1]) .. ", " .. ktox_tostring(p[2]) .. ")" end
function ktox_pairOf(a, b)
    return setmetatable({a, b}, ktox_Pair)
end

ktox_Triple = {}
ktox_Triple.__ktox_class_name = "Triple"
ktox_Triple.__index = function(t, k)
    if k == "first" then return rawget(t, 1) end
    if k == "second" then return rawget(t, 2) end
    if k == "third" then return rawget(t, 3) end
    return ktox_Triple[k]
end
ktox_Triple.__ktox_eq = function(a, b)
    if rawequal(a, b) then return true end
    if type(a) ~= "table" or type(b) ~= "table" then return false end
    return ktox_deepEquals(a[1], b[1]) and ktox_deepEquals(a[2], b[2]) and ktox_deepEquals(a[3], b[3])
end
ktox_Triple.__eq = ktox_Triple.__ktox_eq
ktox_Triple.equals = function(a, b) return ktox_Triple.__ktox_eq(a, b) end
ktox_Triple.__tostring = function(t)
    return "(" .. ktox_tostring(t[1]) .. ", " .. ktox_tostring(t[2]) .. ", " .. ktox_tostring(t[3]) .. ")"
end
function ktox_tripleOf(a, b, c)
    return setmetatable({a, b, c}, ktox_Triple)
end

-- Kotlin's `==` between two values whose TYPE does not say what they are (an Any, a type parameter, a Collection): the
-- value's own equals. A list's is its elements in order, a set's its members, a map's its entries; an instance's is
-- its class's comparer, which a value that came over the wire answers to as well; anything else is itself alone.
function ktox_anyEquals(a, b)
    if a == b then return true end
    if type(a) ~= "table" or type(b) ~= "table" then return false end
    local ma, mb = getmetatable(a), getmetatable(b)
    if ma == nil and mb == nil then return ktox_deepEquals(a, b) end
    if ktox_isMapValue(a) or ktox_isMapValue(b) then
        return ktox_isMapValue(a) and ktox_isMapValue(b) and ktox_deepEquals(a, b)
    end
    -- `a`'s equals decides, as Kotlin's `a == b` calls it: its class's comparer, or the override an object expression
    -- marks with `__ktox_equals` over a class that declares none. A record from the wire, of no class, is compared by
    -- the class of the value it meets; an instance of a class declaring no equality is equal only to itself.
    local eq = (ma == nil and type(mb) == "table" and mb.__ktox_eq) or (type(ma) == "table" and ma.__ktox_eq)
    if type(eq) == "function" then return eq(a, b) == true end
    if rawget(a, "__ktox_equals") == true then return a.equals(a, b) == true end
    return false
end

-- The comparer of values whose type does not say what they are equal to (core's OWN_EQUALITY_COMPARER: the elements of a
-- List<Event>, the keys of a Map<Any, V>): each value's own equals.
ktox_OwnEquality = {}
ktox_OwnEquality.__ktox_eq = function(a, b) return ktox_anyEquals(a, b) end

-- Whether `==` on v answers by v's identity alone, so that a raw lookup is the whole of a search by ktox_OwnEquality: a
-- scalar (a table key finds its equal), or a value of a class that declares no equality - an engine's handle, an
-- instance with no comparer, an object expression that overrides nothing. A table without a class is a record or a
-- collection, equal to another by its contents. A map keyed by an interface stays a lookup for the units it holds.
function ktox_identityEqual(v)
    if type(v) ~= "table" then return true end
    if rawget(v, "__ktox_equals") == true or _ktox_sets[v] then return false end
    local mt = getmetatable(v)
    if type(mt) ~= "table" then return false end
    if mt == ktox_Object then return true end
    return mt.__ktox_eq == nil and rawget(mt, "__ktox_keys") == nil
end

function ktox_deepEqualsUnordered(a, b)
    if a == b then return true end
    if type(a) ~= "table" or type(b) ~= "table" then return false end
    if #a ~= #b then return false end
    for i = 1, #a do
        local found = false
        for j = 1, #b do
            if a[i] == b[j] or ktox_deepEquals(a[i], b[j]) then found = true; break end
        end
        if not found then return false end
    end
    return true
end

--- Kotlin's `toString()`, which spells the absent value "null" — lua's spells it "nil".
---
--- A template is the one place the difference is VISIBLE rather than internal: `"v=$s"` with a null
--- `s` reads "v=null" in Kotlin and read "v=nil" here.
-- Kotlin's toString for a Pair or a Triple, which lua represents as a table like a list's: "(a, 1)". Only the
-- emitter knows a table is one, from its type, and it passes the ARITY, because a nil element leaves a hole a
-- length operator does not count.
function ktox_tupletostring(v, arity)
    if v == nil then return "null" end
    local parts = {}
    for i = 1, arity do parts[i] = ktox_tostring(v[i]) end
    return "(" .. table.concat(parts, ", ") .. ")"
end

-- Kotlin's Double.toString, which lua's tostring is not: lua writes a whole-valued double without a fraction ("1"
-- for 1.0, "2" for 10.0 / 5) where Kotlin writes "1.0" and "2.0". Only the static type says a value is a Double, so
-- the emitter calls this where it knows.
--
-- Kotlin's shape (Java's): a NaN is "NaN" and the infinities are "Infinity"/"-Infinity"; zero keeps its sign as
-- "0.0"/"-0.0"; a magnitude in [1e-3, 1e7) is written plainly with at least one digit after the point; anything else
-- is written as d.dddEn, the mantissa in [1, 10) with at least one fraction digit. The digits are the SHORTEST that
-- read back as the same number, which is what Kotlin prints.
--
-- The digits come from a round-trip loop rather than one format string, because the VMs do not agree on what a format
-- string means: LuaJIT's `%.1g` of 0.1 is "0.1" where LuaJ's is Java's own shortest form, and their exponent spelling
-- differs ("1e+20" against "1.0E20"). Both parse a decimal string the same way, so the loop converges to the same
-- digits on both, and this reads either spelling back.
-- Every constant here is written as a power of two, which a double holds exactly, rather than as a decimal.
local KTOX_FLOAT_SPLIT = 2 ^ 29 + 1               -- Veltkamp's constant for 53 - 24 bits
local KTOX_FLOAT_MIN_NORMAL = 2 ^ -126
local KTOX_FLOAT_MAX = (2 - 2 ^ -23) * 2 ^ 127
local KTOX_FLOAT_OVERFLOW = (2 - 2 ^ -24) * 2 ^ 127 -- halfway to 2^128: above this a Float is infinite
local KTOX_FLOAT_SUBNORMAL_SCALE = 2 ^ 149        -- puts the smallest subnormal Float on 1

-- Rounds a double to the nearest IEEE binary32, the way Kotlin's Float rounds after every operation.
--
-- Lua has one number type and no access to its bits, so this is Veltkamp's splitting: with C = 2^(53-24)+1,
-- `(v*C) - ((v*C) - v)` is v rounded to 24 significant bits, to nearest and ties to even, exactly - the same
-- arithmetic double-double libraries split with. It holds for every normal Float; a SUBNORMAL one has fewer than 24
-- bits, so it is rounded on the integer grid its exponent allows instead, and a magnitude past the last Float is
-- infinite as it is in Kotlin.
function ktox_fround(v)
    if v ~= v or v == math.huge or v == -math.huge or v == 0 then return v end
    local sign = 1
    if v < 0 then
        sign = -1
        v = -v
    end
    if v >= KTOX_FLOAT_OVERFLOW then return sign * math.huge end
    if v < KTOX_FLOAT_MIN_NORMAL then
        local scaled = v * KTOX_FLOAT_SUBNORMAL_SCALE
        local whole = math.floor(scaled)
        local rest = scaled - whole
        if rest > 0.5 or (rest == 0.5 and whole % 2 == 1) then whole = whole + 1 end
        return sign * (whole / KTOX_FLOAT_SUBNORMAL_SCALE)
    end
    local split = v * KTOX_FLOAT_SPLIT
    local rounded = split - (split - v)
    if rounded > KTOX_FLOAT_MAX then return sign * math.huge end
    return sign * rounded
end

-- The shortest run of the significant DIGITS of v that still reads back as v through [readBack].
--
-- Kotlin prints a Float with the fewest digits that read back as the same FLOAT, which is fewer than the same value
-- needs as a double: 1.0f/3 is "0.33333334" where the double it is held in needs "0.3333333432674408". The candidates
-- are cut from the digits themselves and rounded as a decimal string, because the VMs do not agree about what a
-- format PRECISION means - LuaJ answers Java's own shortest form whatever it is asked for, which never shortens.
local function ktox_shorten_digits(digits, exponent, v, readBack)
    for precision = 1, #digits - 1 do
        local head = digits:sub(1, precision)
        local shortened = head
        local shortenedExponent = exponent
        if tonumber(digits:sub(precision + 1, precision + 1)) >= 5 then
            local carried = tostring(tonumber(head) + 1)
            if #carried > precision then
                -- 99 rounds up to 100: one digit more than asked for, so one decimal place higher.
                carried = carried:sub(1, precision)
                shortenedExponent = shortenedExponent + 1
            end
            shortened = carried
        end
        if readBack(shortened .. "e" .. tostring(shortenedExponent - precision + 1)) == v then
            return (shortened:gsub("0+$", "")), shortenedExponent
        end
    end
    return digits, exponent
end

-- The shared body. A Float and a Double are written the same way and differ only in how many digits "reads back as
-- the same number" leaves: [shorten] is the Float's rounding, and nil for a Double, which is already shortest.
local function ktox_floating_string(v, shorten)
    if v ~= v then return "NaN" end
    if v == math.huge then return "Infinity" end
    if v == -math.huge then return "-Infinity" end
    local sign = ""
    if v < 0 or (v == 0 and 1 / v < 0) then
        sign = "-"
        v = -v
    end
    if v == 0 then return sign .. "0.0" end
    local text
    for precision = 1, 17 do
        text = string.format("%." .. precision .. "g", v)
        if tonumber(text) == v then break end
    end
    local mantissa, writtenExponent = text:match("^([%d%.]+)[eE]([-+]?%d+)$")
    local exponent = 0
    if mantissa == nil then
        mantissa = text
    else
        exponent = tonumber(writtenExponent)
    end
    local whole, fraction = mantissa:match("^(%d*)%.?(%d*)$")
    whole = whole or ""
    fraction = fraction or ""
    local digits = whole .. fraction
    local leadingZeros = digits:match("^(0*)")
    digits = digits:sub(#leadingZeros + 1)
    -- The decimal exponent of the first significant digit.
    exponent = exponent + #whole - #leadingZeros - 1
    digits = digits:gsub("0+$", "")
    if digits == "" then
        digits = "0"
        exponent = 0
    end
    if shorten ~= nil then
        digits, exponent = ktox_shorten_digits(digits, exponent, v, shorten)
        if digits == "" then digits = "0" end
    end
    if exponent >= -3 and exponent < 7 then
        if exponent >= 0 then
            local head = digits:sub(1, exponent + 1)
            if #head < exponent + 1 then head = head .. string.rep("0", exponent + 1 - #head) end
            local tail = digits:sub(exponent + 2)
            if tail == "" then tail = "0" end
            return sign .. head .. "." .. tail
        end
        return sign .. "0." .. string.rep("0", -exponent - 1) .. digits
    end
    local head = digits:sub(1, 1)
    local tail = digits:sub(2)
    if tail == "" then tail = "0" end
    return sign .. head .. "." .. tail .. "E" .. tostring(exponent)
end

-- Every digit of a whole number and no negative zero, as Kotlin prints an integer. No format is portable: LuaJ writes
-- `%d` in 32 bits (3000000001 read -1294967295) and `%.0f` as Java's double text ("2.0"), and LuaJIT's tostring keeps
-- 14 significant digits. Below 1e14 every VM's tostring is exact; above it the digits are taken by arithmetic, which
-- is exact for every integer a double holds.
function ktox_integer_digits(v)
    if v == 0 then return "0" end
    if v > -1e14 and v < 1e14 then return tostring(v) end
    local negative = v < 0
    if negative then v = -v end
    local digits, n = {}, 0
    while v >= 1 do
        local d = v % 10
        n = n + 1
        digits[n] = string.char(48 + d)
        v = (v - d) / 10
    end
    local out = {}
    for i = n, 1, -1 do out[n - i + 1] = digits[i] end
    return (negative and "-" or "") .. table.concat(out)
end

-- A Long prints every digit, as Kotlin prints it: LuaJIT's own printer keeps 14 significant digits, and wrote
-- 9007199254740990 as "9.007199254741e+15".
function ktox_tostring_long(v)
    if v == nil then return "null" end
    return ktox_integer_digits(v)
end

function ktox_tostring_double(v)
    -- A Double? that is null prints as Kotlin prints it (the formatter compared nil with a number).
    if v == nil then return "null" end
    return ktox_floating_string(v, nil)
end

-- Kotlin's Float is IEEE binary32, so it prints the shortest decimal that reads back as the same FLOAT: 1.0f/3 is
-- "0.33333334", not the double's "0.3333333432674408" that holds it.
function ktox_tostring_float(v)
    -- A Float? that is null prints as Kotlin prints it, as a Double? does.
    if v == nil then return "null" end
    return ktox_floating_string(v, function(text) return ktox_fround(tonumber(text)) end)
end

function ktox_tostring(v)
    if v == nil then return "null" end
    -- A collection prints its CONTENTS in Kotlin — "[1, 2]" for a list or set, "{a=1}" for a map.
    -- lua's tostring answers the address instead, so every logged collection read as
    -- "table: 0x1f2a3b" and every string template built from one carried it.
    --
    -- Only a table with no __tostring of its own: a transpiled class has one, and its own toString
    -- is what Kotlin would print.
    if type(v) == "table" then
        -- A range prints its bounds (`0..2`), not its elements.
        local range = ktox_rangeText(v)
        if range ~= nil then return range end
        local meta = getmetatable(v)
        -- An object expression prints by its own toString when it overrides one.
        if meta == ktox_Object and type(v.toString) == "function" then return v.toString(v) end
        if meta == nil or meta.__tostring == nil then
            -- An ordered map IS a map, whatever its keys: an integer-keyed one has an array
            -- part, and the `#v > 0` sniff below would print it as a LIST. The sidecar is the
            -- one place the map-ness is recorded, so it decides first — and its key list makes
            -- the print insertion-ordered, the way Kotlin's LinkedHashMap toString is.
            local ordered = type(meta) == "table" and rawget(meta, "__ktox_keys") ~= nil
            local n = #v
            if n > 0 and not ordered then
                local parts = {}
                for i = 1, n do parts[i] = ktox_tostring(v[i]) end
                return "[" .. table.concat(parts, ", ") .. "]"
            end
            local parts, count = {}, 0
            for k, entry in ktox_mpairs(v) do
                count = count + 1
                parts[count] = ktox_tostring(k) .. "=" .. ktox_tostring(entry)
            end
            if count == 0 then return ordered and "{}" or "[]" end
            return "{" .. table.concat(parts, ", ") .. "}"
        end
    end
    -- A whole number prints every digit and no negative zero, as a Kotlin integer does: LuaJIT keeps 14 significant
    -- digits and writes an integral -0 as "-0". A value core knows is floating has its own printer
    -- (ktox_tostring_double); the numbers that come here untyped are the integers the program holds.
    if type(v) == "number" then
        if v == math.floor(v) and v > -9.2233720368547758e18 and v < 9.2233720368547758e18 then
            return ktox_integer_digits(v)
        end
        -- Any other number is a Double (or a Float, written as the Double it is here): the shortest digits that read
        -- back as it, as Kotlin prints it. lua's own tostring keeps 14 significant digits ("2.3333333333333" for
        -- 7.0 / 3) and writes "inf" and "nan".
        return ktox_floating_string(v, nil)
    end
    return tostring(v)
end

-- contentToString / contentDeepToString: an array is a list here, printed as one.
ktox_contentToString = ktox_tostring
ktox_contentDeepToString = ktox_tostring

-- -------------------------------------------------------------------------
-- StringBuilder: Kotlin's, with its members under their Kotlin names; `length` is a field kept in step with the
-- text, since a property read is a field read here. `buildString { }` lowers to one (core).
ktox_StringBuilder_mt = {}
ktox_StringBuilder_mt.__index = ktox_StringBuilder_mt
ktox_StringBuilder_mt.__tostring = function(self) return self:toString() end
ktox_StringBuilder_mt.__ktox_class_name = "StringBuilder"
function ktox_StringBuilder(initial)
    local self = setmetatable({ text = "", length = 0 }, ktox_StringBuilder_mt)
    if initial ~= nil and type(initial) ~= "number" then self:append(initial) end
    return self
end
function ktox_StringBuilder_mt:append(value)
    self.text = self.text .. ktox_tostring(value)
    self.length = #self.text
    return self
end
function ktox_StringBuilder_mt:appendLine(value)
    if value ~= nil then self:append(value) end
    return self:append("\n")
end
function ktox_StringBuilder_mt:toString() return self.text end
function ktox_StringBuilder_mt:clear()
    self.text = ""
    self.length = 0
    return self
end
function ktox_StringBuilder_mt:insert(index, value)
    self.text = self.text:sub(1, index) .. ktox_tostring(value) .. self.text:sub(index + 1)
    self.length = #self.text
    return self
end
function ktox_StringBuilder_mt:reverse()
    self.text = self.text:reverse()
    return self
end
function ktox_StringBuilder_mt:deleteAt(index)
    self.text = self.text:sub(1, index) .. self.text:sub(index + 2)
    self.length = #self.text
    return self
end
function ktox_StringBuilder_mt:get(index) return self.text:sub(index + 1, index + 1) end
-- setLength: Kotlin's - truncates, or pads with the NUL character.
function ktox_StringBuilder_mt:setLength(n)
    local len = #self.text
    if n < len then self.text = self.text:sub(1, n) else self.text = self.text .. string.rep("\0", n - len) end
    self.length = #self.text
end
function ktox_StringBuilder_mt:indexOf(s, startIndex) return ktox_indexOf(self.text, s, startIndex) end
function ktox_StringBuilder_mt:lastIndexOf(s, startIndex) return ktox_lastIndexOf(self.text, s, startIndex) end
function ktox_StringBuilder_mt:substring(startIndex, endIndex) return ktox_substring(self.text, startIndex, endIndex) end
-- subSequence: the characters from startIndex up to (not including) endIndex, as a string.
function ktox_StringBuilder_mt:subSequence(startIndex, endIndex) return ktox_substring(self.text, startIndex, endIndex) end
-- set / setCharAt: the character at the index replaced.
function ktox_StringBuilder_mt:set(index, c)
    self.text = self.text:sub(1, index) .. c .. self.text:sub(index + 2)
end
ktox_StringBuilder_mt.setCharAt = ktox_StringBuilder_mt.set
-- deleteRange: the characters from startIndex up to (not including) endIndex removed.
function ktox_StringBuilder_mt:deleteRange(startIndex, endIndex)
    self.text = self.text:sub(1, startIndex) .. self.text:sub(endIndex + 1)
    self.length = #self.text
    return self
end

-- -------------------------------------------------------------------------
-- hashCode: Kotlin's (Java's) hash of a value. An Int is itself; a Boolean 1231/1237; a Char (a one-character
-- string here) its code, which is also the String polynomial of it; a String Java's 31-polynomial over its units
-- (bytes here); a Long the xor of its two halves; a Double the xor of the halves of its IEEE bits; a List the
-- 31-polynomial from 1; a Set the sum of its members (ktox_hashCodeSet - a set is an array table here, so the
-- emitter says which); a Map the sum of key xor value; a Pair/Triple/data class Kotlin's generated one; nil 0. A
-- whole-number Double is an Int here: one number type (documented). A plain object hashes by an identity id.
local ktox_identity_ids = setmetatable({}, { __mode = "k" })
local ktox_next_identity = 0
local function ktox_double_halves(v)
    if v ~= v then return 2146959360, 0 end
    if v == math.huge then return 2146435072, 0 end
    if v == -math.huge then return -1048576, 0 end
    local sign = 0
    if v < 0 or (v == 0 and 1 / v < 0) then sign = 2147483648; v = -v end
    if v == 0 then return sign, 0 end
    local m, e = math.frexp(v)
    e = e - 1
    local biased = e + 1023
    if biased <= 0 then
        local mant = v / (2 ^ -1074)
        local hi = math.floor(mant / 4294967296)
        return sign + hi, mant - hi * 4294967296
    end
    local frac = (m * 2 - 1) * 4503599627370496
    local hi = math.floor(frac / 4294967296)
    return sign + biased * 1048576 + hi, frac - hi * 4294967296
end
function ktox_hashCode(v)
    if v == nil or v == ktox_null then return 0 end
    local t = type(v)
    if t == "boolean" then return v and 1231 or 1237 end
    if t == "number" then
        if v == math.floor(v) and v >= -2147483648 and v <= 2147483647 then return v end
        if v == math.floor(v) and v > -9007199254740992 and v < 9007199254740992 then
            local hi = math.floor(v / 4294967296)
            return ktox_wrap32(bit.bxor(bit.tobit(v - hi * 4294967296), bit.tobit(hi)))
        end
        local hi, lo = ktox_double_halves(v)
        return ktox_wrap32(bit.bxor(bit.tobit(lo), bit.tobit(hi)))
    end
    if t == "string" then
        local h = 0
        for i = 1, #v do h = ktox_wrap32(ktox_imul(h, 31) + v:byte(i)) end
        return h
    end
    if t == "table" then
        if type(v.hashCode) == "function" then return v:hashCode() end
        local mt = getmetatable(v)
        local cls = type(mt) == "table" and rawget(mt, "__ktox_class_name") or nil
        if cls == nil and type(mt) == "table" and mt.__index ~= nil then cls = rawget(mt, "__ktox_class_name") end
        if cls == "Pair" then return ktox_wrap32(ktox_imul(ktox_hashCode(v.first), 31) + ktox_hashCode(v.second)) end
        if cls == "Triple" then
            local h = ktox_wrap32(ktox_imul(ktox_hashCode(v.first), 31) + ktox_hashCode(v.second))
            return ktox_wrap32(ktox_imul(h, 31) + ktox_hashCode(v.third))
        end
        if type(mt) == "table" and rawget(mt, "__ktox_keys") ~= nil then
            local h = 0
            for k, val in ktox_mpairs(v) do h = ktox_wrap32(h + bit.bxor(ktox_hashCode(ktox_unbox(k)), ktox_hashCode(ktox_unbox(val)))) end
            return h
        end
        if _ktox_sets[v] then return ktox_hashCodeSet(v) end
        if mt == nil or mt.__index == nil then
            local h = 1
            for i = 1, #v do h = ktox_wrap32(ktox_imul(h, 31) + ktox_hashCode(ktox_unbox(v[i]))) end
            return h
        end
        local id = ktox_identity_ids[v]
        if id == nil then ktox_next_identity = ktox_next_identity + 1; id = ktox_next_identity; ktox_identity_ids[v] = id end
        return id
    end
    return 0
end
function ktox_hashCodeSet(v)
    local h = 0
    for i = 1, #v do h = ktox_wrap32(h + ktox_hashCode(ktox_unbox(v[i]))) end
    return h
end
