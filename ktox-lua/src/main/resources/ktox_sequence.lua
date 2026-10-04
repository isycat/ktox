-- ktox_sequence.lua
-- KtoxSequence: lazy, element-at-a-time sequence for the ktox Lua runtime.
--
-- Each sequence wraps a *generator factory*: a zero-argument function that,
-- when called, returns a fresh *generator* closure.  A generator is a
-- zero-argument function that returns the next element in the sequence each
-- time it is called, and nil when the sequence is exhausted.
--
-- Intermediate operations (filter, map, take, …) compose generator factories
-- without touching any data — no element is read until a terminal operation
-- triggers evaluation.  Terminal operations (toList, fold, any, …) call the
-- factory once to obtain a generator, then pull elements through the entire
-- pipeline one at a time — exactly as Kotlin sequences work.  Short-circuit
-- terminals (any, all, find, first, take) stop pulling as soon as they have
-- their answer, so upstream elements are never computed needlessly.
--
-- Usage:
--   local result = ktox_asSequence({1, 2, 3, 4, 5})
--                      :filter(function(it) return it % 2 == 0 end)
--                      :map(function(it) return it * 10 end)
--                      :toList()
--   -- result = {20, 40}
--
-- ktox_asSequence() is defined in ktox-lib.lua and lazy-loads this file on
-- first call.  All standalone ktox_XXX helpers (ktox_filter, ktox_map, …) are
-- still defined in ktox-lib and remain available for direct use.

if _G.ktox_sequence_loaded then return end
_G.ktox_sequence_loaded = true

require("ktox-lib")

-- -------------------------------------------------------------------------
-- KtoxSequence metatype
-- -------------------------------------------------------------------------

local KtoxSequence = {}
KtoxSequence.__index = KtoxSequence

-- Internal: create a sequence from a generator factory.
-- gen_factory: () -> generator, where generator: () -> value | nil
local function _seq(gen_factory)
    return setmetatable({_gen = gen_factory}, KtoxSequence)
end

-- -------------------------------------------------------------------------
-- Factory
-- -------------------------------------------------------------------------

--- Creates a KtoxSequence wrapping the given table.
function KtoxSequence.of(t)
    return _seq(function()
        local i, n = 0, #t
        return function()
            i = i + 1
            if i <= n then return t[i] end
        end
    end)
end

--- Creates a lazy generative KtoxSequence.
-- Mirrors Kotlin's generateSequence overloads:
--   KtoxSequence.generate(seed, nextFn)   -- seed is a value
--   KtoxSequence.generate(seedFn, nextFn) -- seedFn() supplies the initial element
-- Sequence terminates when nextFn returns nil.
function KtoxSequence.generate(seedOrFn, nextFn)
    -- `generateSequence { }`: the one function answers each element, and null ends the sequence.
    if nextFn == nil then
        return _seq(function() return seedOrFn end)
    end
    -- The seed is asked for at the first pull and each next value at the pull that takes it, as Kotlin's generator
    -- computes them: a loop that stops at a value never runs the function for the one after it.
    return _seq(function()
        local current
        local started = false
        return function()
            if not started then
                started = true
                if type(seedOrFn) == "function" then
                    current = seedOrFn()
                else
                    current = seedOrFn
                end
            elseif current ~= nil then
                current = nextFn(current)
            end
            return current
        end
    end)
end

--- Creates a KtoxSequence from a generator factory: the runtime's own way in (an iterator's asSequence).
function KtoxSequence.walking(gen_factory)
    return _seq(gen_factory)
end

-- Make KtoxSequence globally available so ktox_asSequence (in ktox-lib) can find it.
_G.KtoxSequence = KtoxSequence

-- -------------------------------------------------------------------------
-- Internal helpers
-- -------------------------------------------------------------------------

-- Drain a generator into a new list.
local function _drain(gen)
    local r, n = {}, 0
    local v = gen()
    while v ~= nil do
        n = n + 1; r[n] = v
        v = gen()
    end
    return r
end

-- What a transform answered, as the list flatMap and flatten walk: a sequence is drained, a list is itself.
local function _listed(v)
    if getmetatable(v) == KtoxSequence then return _drain(v._gen()) end
    return v
end

-- Wrap a plain table in a one-shot generator.
local function _tgen(t)
    local i, n = 0, #t
    return function()
        i = i + 1
        if i <= n then return t[i] end
    end
end

-- -------------------------------------------------------------------------
-- Intermediate operations
-- (compose generator factories — no data touched until a terminal runs)
-- -------------------------------------------------------------------------

function KtoxSequence:filter(pred)
    local up = self._gen
    return _seq(function()
        local gen = up()
        return function()
            while true do
                local v = gen()
                if v == nil then return nil end
                if pred(v) then return v end
            end
        end
    end)
end

function KtoxSequence:filterNot(pred)
    local up = self._gen
    return _seq(function()
        local gen = up()
        return function()
            while true do
                local v = gen()
                if v == nil then return nil end
                if not pred(v) then return v end
            end
        end
    end)
end

function KtoxSequence:filterNotNull()
    -- In the generator protocol nil signals end-of-stream, so every delivered
    -- element is already non-null; filterNotNull is a no-op.
    return self
end

function KtoxSequence:filterIndexed(pred)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local i = 0
        return function()
            while true do
                local v = gen()
                if v == nil then return nil end
                local idx = i; i = i + 1
                if pred(idx, v) then return v end
            end
        end
    end)
end

function KtoxSequence:filterIsInstance(cls)
    local up = self._gen
    return _seq(function()
        local gen = up()
        return function()
            while true do
                local v = gen()
                if v == nil then return nil end
                -- The SHARED `is T` test. Metatable IDENTITY can never match a String or an Int (they
                -- are not tables at all) and misses every subclass, and with the type argument dropped
                -- by the emitter `cls` was always nil — so this silently answered NOTHING.
                if ktox_isinstance_of(v, cls) then return v end
            end
        end
    end)
end

function KtoxSequence:map(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        return function()
            local v = gen()
            if v == nil then return nil end
            return fn(v)
        end
    end)
end

function KtoxSequence:mapNotNull(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        return function()
            while true do
                local v = gen()
                if v == nil then return nil end
                local r = fn(v)
                if r ~= nil then return r end
            end
        end
    end)
end

function KtoxSequence:mapIndexed(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local i = 0
        return function()
            local v = gen()
            if v == nil then return nil end
            local r = fn(i, v); i = i + 1
            return r
        end
    end)
end

function KtoxSequence:mapIndexedNotNull(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local i = 0
        return function()
            while true do
                local v = gen()
                if v == nil then return nil end
                local r = fn(i, v); i = i + 1
                if r ~= nil then return r end
            end
        end
    end)
end

function KtoxSequence:flatMap(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local inner, inner_i, inner_n = nil, 0, 0
        return function()
            while true do
                if inner then
                    inner_i = inner_i + 1
                    if inner_i <= inner_n then return inner[inner_i] end
                    inner = nil
                end
                local v = gen()
                if v == nil then return nil end
                inner = _listed(fn(v)); inner_i = 0; inner_n = #inner
            end
        end
    end)
end

function KtoxSequence:flatMapIndexed(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local inner, inner_i, inner_n, idx = nil, 0, 0, 0
        return function()
            while true do
                if inner then
                    inner_i = inner_i + 1
                    if inner_i <= inner_n then return inner[inner_i] end
                    inner = nil
                end
                local v = gen()
                if v == nil then return nil end
                inner = _listed(fn(idx, v)); idx = idx + 1; inner_i = 0; inner_n = #inner
            end
        end
    end)
end

function KtoxSequence:flatten()
    local up = self._gen
    return _seq(function()
        local gen = up()
        local inner, inner_i, inner_n = nil, 0, 0
        return function()
            while true do
                if inner then
                    inner_i = inner_i + 1
                    if inner_i <= inner_n then return inner[inner_i] end
                    inner = nil
                end
                local v = gen()
                if v == nil then return nil end
                inner = _listed(v); inner_i = 0; inner_n = #inner
            end
        end
    end)
end

function KtoxSequence:take(n)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local count = 0
        return function()
            if count >= n then return nil end
            local v = gen()
            if v == nil then return nil end
            count = count + 1
            return v
        end
    end)
end

function KtoxSequence:takeWhile(pred)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local done = false
        return function()
            if done then return nil end
            local v = gen()
            if v == nil or not pred(v) then done = true; return nil end
            return v
        end
    end)
end

function KtoxSequence:drop(n)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local skipped = false
        return function()
            if not skipped then
                for _ = 1, n do
                    if gen() == nil then skipped = true; return nil end
                end
                skipped = true
            end
            return gen()
        end
    end)
end

function KtoxSequence:dropWhile(pred)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local dropping = true
        return function()
            if dropping then
                while true do
                    local v = gen()
                    if v == nil then return nil end
                    if not pred(v) then dropping = false; return v end
                end
            end
            return gen()
        end
    end)
end

function KtoxSequence:distinct()
    local up = self._gen
    return _seq(function()
        local gen = up()
        local seen = {}
        return function()
            while true do
                local v = gen()
                if v == nil then return nil end
                if not seen[v] then seen[v] = true; return v end
            end
        end
    end)
end

function KtoxSequence:distinctBy(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local seen = {}
        return function()
            while true do
                local v = gen()
                if v == nil then return nil end
                local k = fn(v)
                if not seen[k] then seen[k] = true; return v end
            end
        end
    end)
end

-- sorted / reversed need all elements before they can emit any; they drain
-- the upstream generator, sort/reverse the buffer, then emit lazily.
--
-- All sorts route through ktox_stable_sorted (ktox-lib.lua, loaded before this
-- module): Kotlin sequence sorts are STABLE, lua's table.sort is not (#145).

function KtoxSequence:sorted()
    local up = self._gen
    return _seq(function()
        local t = ktox_stable_sorted(_drain(up()), function(a, b) return a < b end)
        return _tgen(t)
    end)
end

function KtoxSequence:sortedDescending()
    local up = self._gen
    return _seq(function()
        local t = ktox_stable_sorted(_drain(up()), function(a, b) return a > b end)
        return _tgen(t)
    end)
end

function KtoxSequence:sortedBy(fn)
    local up = self._gen
    return _seq(function()
        local t = ktox_stable_sorted(_drain(up()), function(a, b) return fn(a) < fn(b) end)
        return _tgen(t)
    end)
end

function KtoxSequence:sortedByDescending(fn)
    local up = self._gen
    return _seq(function()
        local t = ktox_stable_sorted(_drain(up()), function(a, b) return fn(a) > fn(b) end)
        return _tgen(t)
    end)
end

function KtoxSequence:sortedWith(cmp)
    local up = self._gen
    return _seq(function()
        -- cmp is a Kotlin THREE-WAY comparator (negative/zero/positive) — the raw
        -- table.sort(t, cmp) form treated any nonzero return as "less" (broken order).
        local t = ktox_stable_sorted(_drain(up()), function(a, b) return cmp(a, b) < 0 end)
        return _tgen(t)
    end)
end

function KtoxSequence:reversed()
    local up = self._gen
    return _seq(function()
        local t = _drain(up())
        local n = #t
        local r = {}
        for i = 1, n do r[i] = t[n - i + 1] end
        return _tgen(r)
    end)
end

function KtoxSequence:onEach(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        return function()
            local v = gen()
            if v == nil then return nil end
            fn(v)
            return v
        end
    end)
end

function KtoxSequence:onEachIndexed(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local i = 0
        return function()
            local v = gen()
            if v == nil then return nil end
            fn(i, v); i = i + 1
            return v
        end
    end)
end

function KtoxSequence:plus(other)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local second = false
        local gen2
        return function()
            if not second then
                local v = gen()
                if v ~= nil then return v end
                second = true
                if type(other) == "table" and getmetatable(other) == KtoxSequence then
                    gen2 = other._gen()
                else
                    gen2 = _tgen(type(other) == "table" and other or {other})
                end
            end
            return gen2()
        end
    end)
end

-- Kotlin's Sequence.minus: ONE element drops its first occurrence; an array or a sequence of elements drops every
-- occurrence of each (the elements are read once, when the sequence is first walked).
function KtoxSequence:minus(other)
    local up = self._gen
    local many = type(other) == "table"
    return _seq(function()
        local gen = up()
        local removed = false
        local drop
        return function()
            while true do
                local v = gen()
                if v == nil then return nil end
                if many then
                    if drop == nil then
                        drop = {}
                        local items = getmetatable(other) == KtoxSequence and other:toList() or other
                        for i = 1, #items do drop[items[i]] = true end
                    end
                    if not drop[v] then return v end
                elseif not removed and v == other then
                    removed = true
                else
                    return v
                end
            end
        end
    end)
end

-- plusElement: appends a single element to the sequence (Kotlin Sequence.plusElement).
function KtoxSequence:plusElement(elem)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local appended = false
        return function()
            if not appended then
                local v = gen()
                if v ~= nil then return v end
                appended = true
                return elem
            end
        end
    end)
end

-- minusElement: removes the first occurrence of elem from the sequence (Kotlin Sequence.minusElement).
function KtoxSequence:minusElement(elem)
    return self:minus(elem)
end

-- isNullOrEmpty: returns true if the sequence produces no elements.
-- (KtoxSequence objects are never Lua nil; this checks emptiness only.)
function KtoxSequence:isNullOrEmpty()
    local gen = self._gen()
    return gen() == nil
end

function KtoxSequence:constrainOnce()
    -- The generator protocol is inherently single-use; this is a no-op.
    return self
end

-- chunked: groups elements into sub-lists of at most `size`, optionally mapping each chunk through
-- `transform`.
--
-- `transform` was missing entirely and a third argument was IGNORED, so `chunked(2) { it.size }`
-- answered [[3, 1], [2]] where Kotlin answers [2, 1] — runs clean, hands the caller lists where it
-- expected numbers. The step/partialWindows slots exist so the emitter can fill every parameter
-- positionally from the RESOLVED argument list and put the trailing lambda in `transform`.
function KtoxSequence:chunked(size, step, partialWindows, transform)
    if not (size > 0) then
        ktox_throw("IllegalArgumentException", "size " .. tostring(size) .. " must be greater than zero.")
    end
    local up = self._gen
    return _seq(function()
        local gen = up()
        local done = false
        return function()
            if done then return nil end
            local chunk, n = {}, 0
            for _ = 1, size do
                local v = gen()
                if v == nil then done = true; break end
                n = n + 1; chunk[n] = v
            end
            if n == 0 then return nil end
            if transform ~= nil then return transform(chunk) end
            return chunk
        end
    end)
end

-- windowed: needs the whole buffer to compute windows correctly.
-- `transform` used to land in `step` (arithmetic on a function), and so did `partialWindows = true`
-- when named.
function KtoxSequence:windowed(size, step, partialWindows, transform)
    local up = self._gen
    step = step or 1
    if partialWindows == nil then partialWindows = false end
    if not (size > 0) or not (step > 0) then
        ktox_throw(
            "IllegalArgumentException",
            "size " .. tostring(size) .. " and step " .. tostring(step) .. " must be greater than zero."
        )
    end
    return _seq(function()
        local buf = _drain(up())
        local pos, n = 1, #buf
        return function()
            while pos <= n do
                local window, count = {}, 0
                for i = pos, math.min(pos + size - 1, n) do
                    count = count + 1; window[count] = buf[i]
                end
                pos = pos + step
                if count == size or (partialWindows and count > 0) then
                    if transform ~= nil then return transform(window) end
                    return window
                end
            end
        end
    end)
end

function KtoxSequence:zipWithNext(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local prev = gen()
        if prev == nil then return function() return nil end end
        return function()
            local cur = gen()
            if cur == nil then return nil end
            local r
            if fn then r = fn(prev, cur) else r = ktox_pairOf(prev, cur) end
            prev = cur
            return r
        end
    end)
end

function KtoxSequence:withIndex()
    local up = self._gen
    return _seq(function()
        local gen = up()
        local i = 0
        return function()
            local v = gen()
            if v == nil then return nil end
            -- BOTH faces: `[1]`/`[2]` for `(i, v)` destructuring AND index/value for property
            -- reads. The two lua withIndex producers used to DISAGREE — ktox-lib's list version
            -- emitted positional pairs and this one keyed records — so the same Kotlin code read
            -- nils on one receiver or the other depending on which it ran over.
            local r = ktox_indexedValue(i, v); i = i + 1
            return r
        end
    end)
end

-- runningFold / scan: emit init then each running accumulation lazily.
function KtoxSequence:runningFold(init, fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local acc = init
        local first = true
        return function()
            if first then first = false; return acc end
            local v = gen()
            if v == nil then return nil end
            acc = fn(acc, v)
            return acc
        end
    end)
end

function KtoxSequence:runningFoldIndexed(init, fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local acc = init
        local i = 0
        local first = true
        return function()
            if first then first = false; return acc end
            local v = gen()
            if v == nil then return nil end
            acc = fn(i, acc, v); i = i + 1
            return acc
        end
    end)
end

function KtoxSequence:runningReduce(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local acc = gen()
        if acc == nil then return function() return nil end end
        local first = true
        return function()
            if first then first = false; return acc end
            local v = gen()
            if v == nil then return nil end
            acc = fn(acc, v)
            return acc
        end
    end)
end

function KtoxSequence:runningReduceIndexed(fn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local acc = gen()
        if acc == nil then return function() return nil end end
        local i = 1
        local first = true
        return function()
            if first then first = false; return acc end
            local v = gen()
            if v == nil then return nil end
            acc = fn(i, acc, v); i = i + 1
            return acc
        end
    end)
end

function KtoxSequence:scan(init, fn)
    return self:runningFold(init, fn)
end

function KtoxSequence:scanIndexed(init, fn)
    return self:runningFoldIndexed(init, fn)
end

-- -------------------------------------------------------------------------
-- Terminal operations
-- (call self._gen() to get a generator, then pull elements element-by-element)
-- -------------------------------------------------------------------------

function KtoxSequence:toList()
    return _drain(self._gen())
end

-- `sequence.iterator()`: Kotlin's Iterator over the sequence, which takes each element when it is asked for it.
local KtoxSequenceIterator = {}
KtoxSequenceIterator.__index = KtoxSequenceIterator

function KtoxSequenceIterator:hasNext()
    if not self.__ahead then
        self.__value = self.__gen()
        self.__ahead = true
    end
    return self.__value ~= nil
end

function KtoxSequenceIterator:next()
    if not self:hasNext() then ktox_throw("NoSuchElementException", "the iterator has no next element") end
    self.__ahead = false
    return self.__value
end

function KtoxSequenceIterator:asSequence()
    local it = self
    return _seq(function()
        return function()
            if it:hasNext() then return it:next() end
        end
    end)
end

function KtoxSequence:iterator()
    return setmetatable({__gen = self._gen(), __ahead = false}, KtoxSequenceIterator)
end

function KtoxSequence:toMutableList()
    return _drain(self._gen())
end

function KtoxSequence:toSet()
    return ktox_toSet(_drain(self._gen()))
end

function KtoxSequence:toMutableSet()
    return ktox_toMutableSet(_drain(self._gen()))
end

function KtoxSequence:toHashSet()
    return ktox_toHashSet(_drain(self._gen()))
end

function KtoxSequence:toSortedSet()
    return ktox_toSortedSet(_drain(self._gen()))
end

function KtoxSequence:toCollection(dst)
    local gen = self._gen()
    local n = #dst
    local v = gen()
    while v ~= nil do n = n + 1; dst[n] = v; v = gen() end
    return dst
end

function KtoxSequence:forEach(fn)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do fn(v); v = gen() end
end

function KtoxSequence:forEachIndexed(fn)
    local gen = self._gen()
    local i = 0
    local v = gen()
    while v ~= nil do fn(i, v); i = i + 1; v = gen() end
end

function KtoxSequence:fold(init, fn)
    local gen = self._gen()
    local acc = init
    local v = gen()
    while v ~= nil do acc = fn(acc, v); v = gen() end
    return acc
end

function KtoxSequence:foldIndexed(init, fn)
    local gen = self._gen()
    local acc, i = init, 0
    local v = gen()
    while v ~= nil do acc = fn(i, acc, v); i = i + 1; v = gen() end
    return acc
end

function KtoxSequence:reduce(fn)
    local gen = self._gen()
    local acc = gen()
    if acc == nil then error("reduce on empty sequence") end
    local v = gen()
    while v ~= nil do acc = fn(acc, v); v = gen() end
    return acc
end

function KtoxSequence:reduceOrNull(fn)
    local gen = self._gen()
    local acc = gen()
    if acc == nil then return nil end
    local v = gen()
    while v ~= nil do acc = fn(acc, v); v = gen() end
    return acc
end

function KtoxSequence:reduceIndexed(fn)
    local gen = self._gen()
    local acc = gen()
    if acc == nil then error("reduce on empty sequence") end
    local i = 1
    local v = gen()
    while v ~= nil do acc = fn(i, acc, v); i = i + 1; v = gen() end
    return acc
end

function KtoxSequence:reduceIndexedOrNull(fn)
    local gen = self._gen()
    local acc = gen()
    if acc == nil then return nil end
    local i = 1
    local v = gen()
    while v ~= nil do acc = fn(i, acc, v); i = i + 1; v = gen() end
    return acc
end

-- Short-circuit: stop as soon as the answer is known.
function KtoxSequence:any(pred)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do
        if pred == nil or pred(v) then return true end
        v = gen()
    end
    return false
end

function KtoxSequence:all(pred)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do
        if not pred(v) then return false end
        v = gen()
    end
    return true
end

function KtoxSequence:none(pred)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do
        if pred == nil or pred(v) then return false end
        v = gen()
    end
    return true
end

function KtoxSequence:count(pred)
    local gen = self._gen()
    local n = 0
    local v = gen()
    while v ~= nil do
        if pred == nil or pred(v) then n = n + 1 end
        v = gen()
    end
    return n
end

function KtoxSequence:sum()
    local gen = self._gen()
    local s = 0
    local v = gen()
    while v ~= nil do s = s + v; v = gen() end
    return s
end

function KtoxSequence:sumOf(fn)
    local gen = self._gen()
    local s = 0
    local v = gen()
    while v ~= nil do s = s + fn(v); v = gen() end
    return s
end

function KtoxSequence:sumBy(fn)
    return self:sumOf(fn)
end

function KtoxSequence:sumByDouble(fn)
    return self:sumOf(fn)
end

function KtoxSequence:average()
    local gen = self._gen()
    local s, n = 0, 0
    local v = gen()
    while v ~= nil do s = s + v; n = n + 1; v = gen() end
    if n == 0 then return 0/0 end
    return s / n
end

function KtoxSequence:min()
    local gen = self._gen()
    local m = gen()
    if m == nil then error("empty sequence") end
    local v = gen()
    while v ~= nil do if v < m then m = v end; v = gen() end
    return m
end

function KtoxSequence:minOrNull()
    local gen = self._gen()
    local m = gen()
    if m == nil then return nil end
    local v = gen()
    while v ~= nil do if v < m then m = v end; v = gen() end
    return m
end

function KtoxSequence:max()
    local gen = self._gen()
    local m = gen()
    if m == nil then error("empty sequence") end
    local v = gen()
    while v ~= nil do if v > m then m = v end; v = gen() end
    return m
end

function KtoxSequence:maxOrNull()
    local gen = self._gen()
    local m = gen()
    if m == nil then return nil end
    local v = gen()
    while v ~= nil do if v > m then m = v end; v = gen() end
    return m
end

function KtoxSequence:minBy(fn)
    local gen = self._gen()
    local best = gen()
    if best == nil then error("empty sequence") end
    local bestKey = fn(best)
    local v = gen()
    while v ~= nil do
        local k = fn(v)
        if k < bestKey then best = v; bestKey = k end
        v = gen()
    end
    return best
end

function KtoxSequence:minByOrNull(fn)
    local gen = self._gen()
    local best = gen()
    if best == nil then return nil end
    local bestKey = fn(best)
    local v = gen()
    while v ~= nil do
        local k = fn(v)
        if k < bestKey then best = v; bestKey = k end
        v = gen()
    end
    return best
end

function KtoxSequence:maxBy(fn)
    local gen = self._gen()
    local best = gen()
    if best == nil then error("empty sequence") end
    local bestKey = fn(best)
    local v = gen()
    while v ~= nil do
        local k = fn(v)
        if k > bestKey then best = v; bestKey = k end
        v = gen()
    end
    return best
end

function KtoxSequence:maxByOrNull(fn)
    local gen = self._gen()
    local best = gen()
    if best == nil then return nil end
    local bestKey = fn(best)
    local v = gen()
    while v ~= nil do
        local k = fn(v)
        if k > bestKey then best = v; bestKey = k end
        v = gen()
    end
    return best
end

function KtoxSequence:minOf(fn)
    local gen = self._gen()
    local v = gen()
    if v == nil then error("empty sequence") end
    local m = fn(v); v = gen()
    while v ~= nil do local k = fn(v); if k < m then m = k end; v = gen() end
    return m
end

function KtoxSequence:minOfOrNull(fn)
    local gen = self._gen()
    local v = gen()
    if v == nil then return nil end
    local m = fn(v); v = gen()
    while v ~= nil do local k = fn(v); if k < m then m = k end; v = gen() end
    return m
end

function KtoxSequence:maxOf(fn)
    local gen = self._gen()
    local v = gen()
    if v == nil then error("empty sequence") end
    local m = fn(v); v = gen()
    while v ~= nil do local k = fn(v); if k > m then m = k end; v = gen() end
    return m
end

function KtoxSequence:maxOfOrNull(fn)
    local gen = self._gen()
    local v = gen()
    if v == nil then return nil end
    local m = fn(v); v = gen()
    while v ~= nil do local k = fn(v); if k > m then m = k end; v = gen() end
    return m
end

function KtoxSequence:minWith(cmp)
    local gen = self._gen()
    local best = gen()
    if best == nil then error("empty sequence") end
    local v = gen()
    while v ~= nil do if cmp(v, best) < 0 then best = v end; v = gen() end
    return best
end

function KtoxSequence:minWithOrNull(cmp)
    local gen = self._gen()
    local best = gen()
    if best == nil then return nil end
    local v = gen()
    while v ~= nil do if cmp(v, best) < 0 then best = v end; v = gen() end
    return best
end

function KtoxSequence:maxWith(cmp)
    local gen = self._gen()
    local best = gen()
    if best == nil then error("empty sequence") end
    local v = gen()
    while v ~= nil do if cmp(v, best) > 0 then best = v end; v = gen() end
    return best
end

function KtoxSequence:maxWithOrNull(cmp)
    local gen = self._gen()
    local best = gen()
    if best == nil then return nil end
    local v = gen()
    while v ~= nil do if cmp(v, best) > 0 then best = v end; v = gen() end
    return best
end

function KtoxSequence:minOfWith(cmp, fn)
    local gen = self._gen()
    local v = gen()
    if v == nil then error("empty sequence") end
    local m = fn(v); v = gen()
    while v ~= nil do local k = fn(v); if cmp(k, m) < 0 then m = k end; v = gen() end
    return m
end

function KtoxSequence:minOfWithOrNull(cmp, fn)
    local gen = self._gen()
    local v = gen()
    if v == nil then return nil end
    local m = fn(v); v = gen()
    while v ~= nil do local k = fn(v); if cmp(k, m) < 0 then m = k end; v = gen() end
    return m
end

function KtoxSequence:maxOfWith(cmp, fn)
    local gen = self._gen()
    local v = gen()
    if v == nil then error("empty sequence") end
    local m = fn(v); v = gen()
    while v ~= nil do local k = fn(v); if cmp(k, m) > 0 then m = k end; v = gen() end
    return m
end

function KtoxSequence:maxOfWithOrNull(cmp, fn)
    local gen = self._gen()
    local v = gen()
    if v == nil then return nil end
    local m = fn(v); v = gen()
    while v ~= nil do local k = fn(v); if cmp(k, m) > 0 then m = k end; v = gen() end
    return m
end

-- Short-circuit search.
function KtoxSequence:find(pred)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do if pred(v) then return v end; v = gen() end
    return nil
end

function KtoxSequence:findLast(pred)
    local gen = self._gen()
    local last = nil
    local v = gen()
    while v ~= nil do if pred(v) then last = v end; v = gen() end
    return last
end

function KtoxSequence:first(pred)
    local gen = self._gen()
    local v = gen()
    if pred == nil then
        if v == nil then error("no such element") end
        return v
    end
    while v ~= nil do if pred(v) then return v end; v = gen() end
    error("no such element")
end

function KtoxSequence:firstOrNull(pred)
    local gen = self._gen()
    local v = gen()
    if pred == nil then return v end
    while v ~= nil do if pred(v) then return v end; v = gen() end
    return nil
end

function KtoxSequence:firstNotNullOf(fn)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do
        local r = fn(v)
        if r ~= nil then return r end
        v = gen()
    end
    error("no such element")
end

function KtoxSequence:firstNotNullOfOrNull(fn)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do
        local r = fn(v)
        if r ~= nil then return r end
        v = gen()
    end
    return nil
end

function KtoxSequence:last(pred)
    local gen = self._gen()
    local last = nil
    local found = false
    local v = gen()
    while v ~= nil do
        if pred == nil or pred(v) then last = v; found = true end
        v = gen()
    end
    if not found then error("no such element") end
    return last
end

function KtoxSequence:lastOrNull(pred)
    local gen = self._gen()
    local last = nil
    local v = gen()
    while v ~= nil do
        if pred == nil or pred(v) then last = v end
        v = gen()
    end
    return last
end

function KtoxSequence:single(pred)
    local gen = self._gen()
    local result = nil
    local found = false
    local v = gen()
    while v ~= nil do
        if pred == nil or pred(v) then
            if found then error("more than one element") end
            result = v; found = true
        end
        v = gen()
    end
    if not found then error("no such element") end
    return result
end

function KtoxSequence:singleOrNull(pred)
    local gen = self._gen()
    local result = nil
    local found = false
    local v = gen()
    while v ~= nil do
        if pred == nil or pred(v) then
            if found then return nil end
            result = v; found = true
        end
        v = gen()
    end
    return result
end

-- Short-circuit containment / index search.
function KtoxSequence:contains(value)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do if v == value then return true end; v = gen() end
    return false
end

function KtoxSequence:indexOf(value)
    local gen = self._gen()
    local i = 0
    local v = gen()
    while v ~= nil do
        if v == value then return i end
        i = i + 1; v = gen()
    end
    return -1
end

function KtoxSequence:indexOfFirst(pred)
    local gen = self._gen()
    local i = 0
    local v = gen()
    while v ~= nil do
        if pred(v) then return i end
        i = i + 1; v = gen()
    end
    return -1
end

function KtoxSequence:indexOfLast(pred)
    local gen = self._gen()
    local i, last = 0, -1
    local v = gen()
    while v ~= nil do
        if pred(v) then last = i end
        i = i + 1; v = gen()
    end
    return last
end

function KtoxSequence:lastIndexOf(value)
    local gen = self._gen()
    local i, last = 0, -1
    local v = gen()
    while v ~= nil do
        if v == value then last = i end
        i = i + 1; v = gen()
    end
    return last
end

function KtoxSequence:elementAt(index)
    local gen = self._gen()
    local i = 0
    local v = gen()
    while v ~= nil do
        if i == index then return v end
        i = i + 1; v = gen()
    end
    error("index out of bounds: " .. index)
end

function KtoxSequence:elementAtOrElse(index, defaultFn)
    local gen = self._gen()
    local i = 0
    local v = gen()
    while v ~= nil do
        if i == index then return v end
        i = i + 1; v = gen()
    end
    return defaultFn(index)
end

function KtoxSequence:elementAtOrNull(index)
    local gen = self._gen()
    local i = 0
    local v = gen()
    while v ~= nil do
        if i == index then return v end
        i = i + 1; v = gen()
    end
    return nil
end

function KtoxSequence:groupBy(fn)
    local gen = self._gen()
    local result = ktox_mapOf()
    local v = gen()
    while v ~= nil do
        local k = fn(v)
        if result[k] == nil then result[k] = {} end
        local g = result[k]; g[#g + 1] = v
        v = gen()
    end
    return result
end

function KtoxSequence:groupByTo(dst, fn)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do
        local k = fn(v)
        if dst[k] == nil then dst[k] = {} end
        local g = dst[k]; g[#g + 1] = v
        v = gen()
    end
    return dst
end

function KtoxSequence:groupingBy(fn)
    return ktox_groupingBy(_drain(self._gen()), fn)
end

function KtoxSequence:associate(fn)
    local gen = self._gen()
    local result = ktox_mapOf()
    local v = gen()
    while v ~= nil do
        local pair = fn(v); result[pair[1]] = pair[2]
        v = gen()
    end
    return result
end

function KtoxSequence:associateBy(fn)
    local gen = self._gen()
    local result = ktox_mapOf()
    local v = gen()
    while v ~= nil do result[fn(v)] = v; v = gen() end
    return result
end

function KtoxSequence:associateByTo(dst, fn)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do dst[fn(v)] = v; v = gen() end
    return dst
end

function KtoxSequence:associateTo(dst, fn)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do
        local pair = fn(v); dst[pair[1]] = pair[2]
        v = gen()
    end
    return dst
end

function KtoxSequence:associateWith(fn)
    local gen = self._gen()
    local result = ktox_mapOf()
    local v = gen()
    while v ~= nil do result[v] = fn(v); v = gen() end
    return result
end

function KtoxSequence:associateWithTo(dst, fn)
    local gen = self._gen()
    local v = gen()
    while v ~= nil do dst[v] = fn(v); v = gen() end
    return dst
end

-- zip is an intermediate op in Kotlin (returns Sequence<Pair>).
function KtoxSequence:zip(other, fn)
    local up = self._gen
    return _seq(function()
        local gen1 = up()
        local gen2 = type(other) == "table" and getmetatable(other) == KtoxSequence
            and other._gen() or _tgen(other)
        return function()
            local v1, v2 = gen1(), gen2()
            if v1 == nil or v2 == nil then return nil end
            if fn then return fn(v1, v2) end
            return ktox_pairOf(v1, v2)
        end
    end)
end

function KtoxSequence:unzip()
    local gen = self._gen()
    local firsts, seconds, n = {}, {}, 0
    local v = gen()
    while v ~= nil do
        n = n + 1; firsts[n] = v[1]; seconds[n] = v[2]
        v = gen()
    end
    return {firsts, seconds}
end

-- Kotlin's FULL signature, matching ktox_joinToString. It used to be (separator, fn), so the emitter's
-- `prefix` landed in the transform slot (`joinToString(prefix = "[", postfix = "]")` → attempt to call
-- a string) and limit/truncated had nowhere to go at all.
function KtoxSequence:joinToString(separator, prefix, postfix, limit, truncated, transform)
    return ktox_joinToString(_drain(self._gen()), separator, prefix, postfix, limit, truncated, transform)
end

-- Sequence<Pair<K, V>>.toMap(). `toMap` lives only in KotlinMetadata.MAP_FUNCTIONS, which neither
-- emitter's reject-guard consulted, so it was neither lowered nor rejected — and NEITHER sequence
-- runtime carried it (`attempt to call a nil value (method 'toMap')`). The FREE-call form was worse: it
-- fell to ktox_toMap, which `pairs()`-copied the WRAPPER table and answered {_gen = <function>}.
function KtoxSequence:toMap(destination)
    local m = destination or ktox_mapOf()
    local gen = self._gen()
    local v = gen()
    while v ~= nil do
        m[v[1]] = v[2]
        v = gen()
    end
    return m
end

function KtoxSequence:joinTo(buffer, separator, fn)
    return ktox_joinTo(_drain(self._gen()), buffer, separator, fn)
end

function KtoxSequence:partition(pred)
    local gen = self._gen()
    local trues, falses, nt, nf = {}, {}, 0, 0
    local v = gen()
    while v ~= nil do
        if pred(v) then nt = nt + 1; trues[nt] = v
        else nf = nf + 1; falses[nf] = v end
        v = gen()
    end
    return {trues, falses}
end

function KtoxSequence:requireNoNulls()
    -- In the generator protocol nil signals end-of-stream, so every delivered
    -- element is already non-null.
    return _drain(self._gen())
end

function KtoxSequence:shuffled()
    return ktox_shuffled(_drain(self._gen()))
end

function KtoxSequence:ifEmpty(defaultFn)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local first = gen()
        if first == nil then
            local d = defaultFn()
            if type(d) == "table" and getmetatable(d) == KtoxSequence then
                return d._gen()
            end
            return _tgen(d)
        end
        local emitted = false
        return function()
            if not emitted then emitted = true; return first end
            return gen()
        end
    end)
end

function KtoxSequence:orEmpty()
    return self
end

function KtoxSequence:asIterable()
    return _drain(self._gen())
end

function KtoxSequence:asSequence()
    return self
end

-- *To variants: append mapped/filtered results into a destination table.

function KtoxSequence:mapTo(dst, fn)
    local gen = self._gen()
    local n = #dst
    local v = gen()
    while v ~= nil do n = n + 1; dst[n] = fn(v); v = gen() end
    return dst
end

function KtoxSequence:mapNotNullTo(dst, fn)
    local gen = self._gen()
    local n = #dst
    local v = gen()
    while v ~= nil do
        local r = fn(v)
        if r ~= nil then n = n + 1; dst[n] = r end
        v = gen()
    end
    return dst
end

function KtoxSequence:mapIndexedTo(dst, fn)
    local gen = self._gen()
    local n, i = #dst, 0
    local v = gen()
    while v ~= nil do n = n + 1; dst[n] = fn(i, v); i = i + 1; v = gen() end
    return dst
end

function KtoxSequence:mapIndexedNotNullTo(dst, fn)
    local gen = self._gen()
    local n, i = #dst, 0
    local v = gen()
    while v ~= nil do
        local r = fn(i, v); i = i + 1
        if r ~= nil then n = n + 1; dst[n] = r end
        v = gen()
    end
    return dst
end

function KtoxSequence:flatMapTo(dst, fn)
    local gen = self._gen()
    local n = #dst
    local v = gen()
    while v ~= nil do
        local inner = fn(v)
        for j = 1, #inner do n = n + 1; dst[n] = inner[j] end
        v = gen()
    end
    return dst
end

function KtoxSequence:flatMapIndexedTo(dst, fn)
    local gen = self._gen()
    local n, i = #dst, 0
    local v = gen()
    while v ~= nil do
        local inner = fn(i, v); i = i + 1
        for j = 1, #inner do n = n + 1; dst[n] = inner[j] end
        v = gen()
    end
    return dst
end

function KtoxSequence:filterTo(dst, pred)
    local gen = self._gen()
    local n = #dst
    local v = gen()
    while v ~= nil do
        if pred(v) then n = n + 1; dst[n] = v end
        v = gen()
    end
    return dst
end

function KtoxSequence:filterNotTo(dst, pred)
    local gen = self._gen()
    local n = #dst
    local v = gen()
    while v ~= nil do
        if not pred(v) then n = n + 1; dst[n] = v end
        v = gen()
    end
    return dst
end

function KtoxSequence:filterNotNullTo(dst)
    -- Every element delivered by the generator is already non-null.
    local gen = self._gen()
    local n = #dst
    local v = gen()
    while v ~= nil do n = n + 1; dst[n] = v; v = gen() end
    return dst
end

function KtoxSequence:filterIndexedTo(dst, pred)
    local gen = self._gen()
    local n, i = #dst, 0
    local v = gen()
    while v ~= nil do
        if pred(i, v) then n = n + 1; dst[n] = v end
        i = i + 1; v = gen()
    end
    return dst
end

function KtoxSequence:filterIsInstanceTo(dst, cls)
    local gen = self._gen()
    local n = #dst
    local v = gen()
    while v ~= nil do
        -- The SHARED `is T` test, as the eager and the lazy filterIsInstance both use. Metatable
        -- IDENTITY can never match a String or an Int (they are not tables at all) and misses every
        -- subclass — the #237 defect, one method over.
        if ktox_isinstance_of(v, cls) then n = n + 1; dst[n] = v end
        v = gen()
    end
    return dst
end

-- -------------------------------------------------------------------------
-- Dispatch patches
-- Wrap every standalone ktox_XXX collection helper so that calling it on a
-- KtoxSequence instance (e.g. ktox_filter(seq, fn)) transparently delegates
-- to the sequence's own lazy method instead of the eager list implementation
-- in ktox-lib.  This makes the transpiler's emitted output:
--   ktox_filter(ktox_asSequence(t), fn)
-- work correctly without any changes to the transpiler itself.
-- -------------------------------------------------------------------------

-- The `seqA + seqB` operator. Emitted by the binary-`+` lowering when the LEFT operand is a Sequence,
-- because a raw lua `+` on two tables is "attempt to perform arithmetic __add on table and table".
function ktox_plusSequence(a, b)
    if getmetatable(a) == KtoxSequence then return a:plus(b) end
    return ktox_plus(a, b)
end

-- `seq - x`: the sequence's own minus (an element, or the elements of an array or a sequence).
function ktox_minusSequence(a, b)
    if getmetatable(a) == KtoxSequence then return a:minus(b) end
    return ktox_minus(a, b)
end

-- Belt and braces: an `__add` metamethod, so an unrecognised receiver concatenates instead of raising.
KtoxSequence.__add = function(a, b) return ktox_plusSequence(a, b) end

-- ktox_iter, sequence-aware: a `for (x in <sequence>)` loop drives the GENERATOR. The ktox-lib fallback
-- walks the array part, which is empty on a sequence wrapper — zero iterations, silently.
local _orig_iter = _G.ktox_iter
_G.ktox_iter = function(t)
    if getmetatable(t) == KtoxSequence then
        local gen = t._gen()
        local i = 0
        return function()
            local v = gen()
            if v == nil then return nil end
            i = i + 1
            return i, v
        end
    end
    return _orig_iter(t)
end

local function _patch(name, method)
    local orig = _G[name]
    if not orig then return end
    _G[name] = function(t, ...)
        if getmetatable(t) == KtoxSequence then return t[method](t, ...) end
        return orig(t, ...)
    end
end

-- Intermediate operations (return a new KtoxSequence)
_patch("ktox_filter",               "filter")
_patch("ktox_filterNot",            "filterNot")
_patch("ktox_filterNotNull",        "filterNotNull")
_patch("ktox_filterIndexed",        "filterIndexed")
_patch("ktox_filterIsInstance",     "filterIsInstance")
_patch("ktox_map",                  "map")
_patch("ktox_mapNotNull",           "mapNotNull")
_patch("ktox_mapIndexed",           "mapIndexed")
_patch("ktox_mapIndexedNotNull",    "mapIndexedNotNull")
_patch("ktox_flatMap",              "flatMap")
_patch("ktox_flatMapIndexed",       "flatMapIndexed")
_patch("ktox_flatten",              "flatten")
_patch("ktox_take",                 "take")
_patch("ktox_takeWhile",            "takeWhile")
_patch("ktox_drop",                 "drop")
_patch("ktox_dropWhile",            "dropWhile")
_patch("ktox_distinct",             "distinct")
_patch("ktox_distinctBy",           "distinctBy")
_patch("ktox_sorted",               "sorted")
_patch("ktox_sortedBy",             "sortedBy")
_patch("ktox_sortedByDescending",   "sortedByDescending")
_patch("ktox_sortedDescending",     "sortedDescending")
_patch("ktox_sortedWith",           "sortedWith")
_patch("ktox_reversed",             "reversed")
_patch("ktox_onEach",               "onEach")
_patch("ktox_onEachIndexed",        "onEachIndexed")
_patch("ktox_chunked",              "chunked")
_patch("ktox_windowed",             "windowed")
_patch("ktox_zipWithNext",          "zipWithNext")
_patch("ktox_withIndex",            "withIndex")
_patch("ktox_runningFold",          "runningFold")
_patch("ktox_runningFoldIndexed",   "runningFoldIndexed")
_patch("ktox_runningReduce",        "runningReduce")
_patch("ktox_runningReduceIndexed", "runningReduceIndexed")
_patch("ktox_scan",                 "scan")
_patch("ktox_scanIndexed",          "scanIndexed")
_patch("ktox_constrainOnce",        "constrainOnce")
_patch("ktox_plus",                 "plus")
_patch("ktox_minus",                "minus")
_patch("ktox_plusElement",          "plusElement")
_patch("ktox_minusElement",         "minusElement")
_patch("ktox_isNullOrEmpty",        "isNullOrEmpty")

-- Terminal operations (materialise and return a value or collection)
_patch("ktox_forEach",              "forEach")
_patch("ktox_forEachIndexed",       "forEachIndexed")
_patch("ktox_fold",                 "fold")
_patch("ktox_foldIndexed",          "foldIndexed")
_patch("ktox_reduce",               "reduce")
_patch("ktox_reduceOrNull",         "reduceOrNull")
_patch("ktox_reduceIndexed",        "reduceIndexed")
_patch("ktox_reduceIndexedOrNull",  "reduceIndexedOrNull")
_patch("ktox_any",                  "any")
_patch("ktox_all",                  "all")
_patch("ktox_none",                 "none")
_patch("ktox_count",                "count")
_patch("ktox_sum",                  "sum")
_patch("ktox_sumOf",                "sumOf")
_patch("ktox_sumBy",                "sumBy")
_patch("ktox_sumByDouble",          "sumByDouble")
_patch("ktox_average",              "average")
_patch("ktox_min",                  "min")
_patch("ktox_minOrNull",            "minOrNull")
_patch("ktox_max",                  "max")
_patch("ktox_maxOrNull",            "maxOrNull")
_patch("ktox_minBy",                "minBy")
_patch("ktox_minByOrNull",          "minByOrNull")
_patch("ktox_maxBy",                "maxBy")
_patch("ktox_maxByOrNull",          "maxByOrNull")
_patch("ktox_minOf",                "minOf")
_patch("ktox_minOfOrNull",          "minOfOrNull")
_patch("ktox_maxOf",                "maxOf")
_patch("ktox_maxOfOrNull",          "maxOfOrNull")
_patch("ktox_minWith",              "minWith")
_patch("ktox_minWithOrNull",        "minWithOrNull")
_patch("ktox_maxWith",              "maxWith")
_patch("ktox_maxWithOrNull",        "maxWithOrNull")
_patch("ktox_minOfWith",            "minOfWith")
_patch("ktox_minOfWithOrNull",      "minOfWithOrNull")
_patch("ktox_maxOfWith",            "maxOfWith")
_patch("ktox_maxOfWithOrNull",      "maxOfWithOrNull")
_patch("ktox_find",                 "find")
_patch("ktox_findLast",             "findLast")
_patch("ktox_first",                "first")
_patch("ktox_firstOrNull",          "firstOrNull")
_patch("ktox_firstNotNullOf",       "firstNotNullOf")
_patch("ktox_firstNotNullOfOrNull", "firstNotNullOfOrNull")
_patch("ktox_last",                 "last")
_patch("ktox_lastOrNull",           "lastOrNull")
_patch("ktox_single",               "single")
_patch("ktox_singleOrNull",         "singleOrNull")
_patch("ktox_contains",             "contains")
_patch("ktox_indexOfFirst",         "indexOfFirst")
_patch("ktox_indexOfLast",          "indexOfLast")
_patch("ktox_elementAt",            "elementAt")
_patch("ktox_elementAtOrElse",      "elementAtOrElse")
_patch("ktox_elementAtOrNull",      "elementAtOrNull")
_patch("ktox_groupBy",              "groupBy")
_patch("ktox_groupByTo",            "groupByTo")
_patch("ktox_groupingBy",           "groupingBy")
_patch("ktox_associate",            "associate")
_patch("ktox_associateBy",          "associateBy")
_patch("ktox_associateByTo",        "associateByTo")
_patch("ktox_associateTo",          "associateTo")
_patch("ktox_associateWith",        "associateWith")
_patch("ktox_associateWithTo",      "associateWithTo")
_patch("ktox_zip",                  "zip")
_patch("ktox_unzip",                "unzip")
_patch("ktox_joinToString",         "joinToString")
_patch("ktox_joinTo",               "joinTo")
_patch("ktox_partition",            "partition")
_patch("ktox_requireNoNulls",       "requireNoNulls")
_patch("ktox_shuffled",             "shuffled")
_patch("ktox_ifEmpty",              "ifEmpty")
_patch("ktox_orEmpty",              "orEmpty")
_patch("ktox_toList",               "toList")
_patch("ktox_toMutableList",        "toMutableList")
-- The FREE-call form of `toMap` fell straight to ktox_toMap, which `pairs()`-copied the WRAPPER table
-- and answered {_gen = <function>} — a map with one junk entry, no error anywhere.
_patch("ktox_toMap",                "toMap")
_patch("ktox_toSet",                "toSet")
_patch("ktox_toMutableSet",         "toMutableSet")
_patch("ktox_toHashSet",            "toHashSet")
_patch("ktox_toSortedSet",          "toSortedSet")
_patch("ktox_toCollection",         "toCollection")
_patch("ktox_asSequence",           "asSequence")
_patch("ktox_asIterable",           "asIterable")

-- *To variants
_patch("ktox_filterTo",             "filterTo")
_patch("ktox_filterNotTo",          "filterNotTo")
_patch("ktox_filterNotNullTo",      "filterNotNullTo")
_patch("ktox_filterIndexedTo",      "filterIndexedTo")
_patch("ktox_filterIsInstanceTo",   "filterIsInstanceTo")
_patch("ktox_mapTo",                "mapTo")
_patch("ktox_mapIndexedTo",         "mapIndexedTo")
_patch("ktox_mapNotNullTo",         "mapNotNullTo")
_patch("ktox_mapIndexedNotNullTo",  "mapIndexedNotNullTo")
_patch("ktox_flatMapTo",            "flatMapTo")
_patch("ktox_flatMapIndexedTo",     "flatMapIndexedTo")

-- ktox_indexOf and ktox_lastIndexOf are overloaded for both strings and
-- collections; guard with a KtoxSequence metatable check before dispatching.
-- Every argument after the needle goes on to the original, as _patch passes
-- them: a String search takes startIndex and ignoreCase there, and a list
-- search the element comparer, and dropping any of them changes the answer.
local _orig_indexOf = _G.ktox_indexOf
if _orig_indexOf then
    _G.ktox_indexOf = function(t, sub, ...)
        if getmetatable(t) == KtoxSequence then return t:indexOf(sub) end
        return _orig_indexOf(t, sub, ...)
    end
end
local _orig_lastIndexOf = _G.ktox_lastIndexOf
if _orig_lastIndexOf then
    _G.ktox_lastIndexOf = function(t, sub, ...)
        if getmetatable(t) == KtoxSequence then return t:lastIndexOf(sub) end
        return _orig_lastIndexOf(t, sub, ...)
    end
end
