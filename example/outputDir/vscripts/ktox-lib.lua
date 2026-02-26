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
-- Require deduplication
-- -------------------------------------------------------------------------

-- ktox_require: deduplicated require. Calls require() at most once per path.
local _ktox_required = {}
function ktox_require(path)
    if _ktox_required[path] then return end
    _ktox_required[path] = true
    return require(path)
end

-- -------------------------------------------------------------------------
-- Scope functions
-- -------------------------------------------------------------------------

-- Kotlin `also`: calls fn(obj), then returns obj.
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

-- -------------------------------------------------------------------------
-- Iteration / side-effects
-- -------------------------------------------------------------------------

-- forEach: calls fn(value) for each element.
function ktox_forEach(t, fn)
    for i = 1, #t do fn(t[i]) end
end

-- forEachIndexed: calls fn(index, value) for each element.
function ktox_forEachIndexed(t, fn)
    for i = 1, #t do fn(i, t[i]) end
end

-- -------------------------------------------------------------------------
-- Transformation
-- -------------------------------------------------------------------------

-- map: returns a new table with fn(value) applied to each element.
function ktox_map(t, fn)
    local n = #t
    local r = {}
    for i = 1, n do r[i] = fn(t[i]) end
    return r
end

-- mapIndexed: like map but fn receives (index, value).
function ktox_mapIndexed(t, fn)
    local n = #t
    local r = {}
    for i = 1, n do r[i] = fn(i, t[i]) end
    return r
end

-- filter: returns a new table containing elements where fn(value) is truthy.
function ktox_filter(t, fn)
    local r, n = {}, 0
    for i = 1, #t do
        local v = t[i]
        if fn(v) then n = n + 1; r[n] = v end
    end
    return r
end

-- filterIndexed: like filter but fn receives (index, value).
function ktox_filterIndexed(t, fn)
    local r, n = {}, 0
    for i = 1, #t do
        local v = t[i]
        if fn(i, v) then n = n + 1; r[n] = v end
    end
    return r
end

-- flatMap: maps each element to a table with fn, then flattens one level.
function ktox_flatMap(t, fn)
    local r, n = {}, 0
    for i = 1, #t do
        local inner = fn(t[i])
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
    for i = 1, #t do acc = fn(acc, t[i]) end
    return acc
end

-- reduce: folds using the first element as the initial accumulator.
-- fn receives (accumulator, value).
function ktox_reduce(t, fn)
    local acc = t[1]
    for i = 2, #t do acc = fn(acc, t[i]) end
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
    for i = 1, #t do s = s + fn(t[i]) end
    return s
end

-- -------------------------------------------------------------------------
-- Predicates
-- -------------------------------------------------------------------------

-- any: true if fn(value) is truthy for at least one element.
function ktox_any(t, fn)
    for i = 1, #t do if fn(t[i]) then return true end end
    return false
end

-- all: true if fn(value) is truthy for every element.
function ktox_all(t, fn)
    for i = 1, #t do if not fn(t[i]) then return false end end
    return true
end

-- none: true if fn(value) is falsy for every element.
function ktox_none(t, fn)
    for i = 1, #t do if fn(t[i]) then return false end end
    return true
end

-- count: number of elements, or number matching fn when provided.
function ktox_count(t, fn)
    if fn == nil then
        local n = #t
        if n > 0 then return n end
        -- t may be a string-keyed map; pairs() is safe for both cases.
        for _ in pairs(t) do n = n + 1 end
        return n
    end
    local n = 0
    for i = 1, #t do if fn(t[i]) then n = n + 1 end end
    return n
end

-- contains: true if value is present in the sequence or is a key in a map.
function ktox_contains(t, value)
    local n = #t
    if n > 0 then
        for i = 1, n do if t[i] == value then return true end end
        return false
    end
    -- Empty table → false; non-empty string-keyed map → key existence check.
    if next(t) == nil then return false end
    return t[value] ~= nil
end

-- -------------------------------------------------------------------------
-- Element access
-- -------------------------------------------------------------------------

-- find / firstOrNull: returns the first element where fn(value) is truthy, or nil.
function ktox_find(t, fn)
    for i = 1, #t do
        local v = t[i]
        if fn(v) then return v end
    end
    return nil
end
ktox_firstOrNull = ktox_find

-- first: returns t[1], or the first element matching fn, errors if not found.
function ktox_first(t, fn)
    if fn == nil then return t[1] end
    for i = 1, #t do
        local v = t[i]
        if fn(v) then return v end
    end
    error("ktox_first: no matching element", 2)
end

-- last: returns t[#t], or the last element matching fn, errors if not found.
function ktox_last(t, fn)
    local n = #t
    if fn == nil then return t[n] end
    for i = n, 1, -1 do
        local v = t[i]
        if fn(v) then return v end
    end
    error("ktox_last: no matching element", 2)
end

-- lastOrNull: last element matching fn, or nil.
function ktox_lastOrNull(t, fn)
    local n = #t
    if fn == nil then return t[n] end
    for i = n, 1, -1 do
        local v = t[i]
        if fn(v) then return v end
    end
    return nil
end

-- minOrNull: smallest element in a numeric sequence, or nil when empty.
function ktox_minOrNull(t)
    local n = #t
    if n == 0 then return nil end
    local m = t[1]
    for i = 2, n do if t[i] < m then m = t[i] end end
    return m
end

-- maxOrNull: largest element in a numeric sequence, or nil when empty.
function ktox_maxOrNull(t)
    local n = #t
    if n == 0 then return nil end
    local m = t[1]
    for i = 2, n do if t[i] > m then m = t[i] end end
    return m
end

-- minByOrNull: element with the smallest fn(element) key, or nil when empty.
function ktox_minByOrNull(t, fn)
    local n = #t
    if n == 0 then return nil end
    local best, bestKey = t[1], fn(t[1])
    for i = 2, n do
        local v = t[i]; local k = fn(v)
        if k < bestKey then best = v; bestKey = k end
    end
    return best
end

-- maxByOrNull: element with the largest fn(element) key, or nil when empty.
function ktox_maxByOrNull(t, fn)
    local n = #t
    if n == 0 then return nil end
    local best, bestKey = t[1], fn(t[1])
    for i = 2, n do
        local v = t[i]; local k = fn(v)
        if k > bestKey then best = v; bestKey = k end
    end
    return best
end

-- -------------------------------------------------------------------------
-- Ordering / deduplication
-- -------------------------------------------------------------------------

-- distinct: returns a copy with duplicate values removed (first occurrence wins).
function ktox_distinct(t)
    local r, n, seen = {}, 0, {}
    for i = 1, #t do
        local v = t[i]
        if not seen[v] then seen[v] = true; n = n + 1; r[n] = v end
    end
    return r
end

-- reversed: returns a new table with elements in reverse order.
function ktox_reversed(t)
    local n = #t
    local r = {}
    for i = 1, n do r[i] = t[n - i + 1] end
    return r
end

-- sortedBy: returns a sorted copy keyed by fn(element) ascending.
function ktox_sortedBy(t, fn)
    local n = #t
    local r = {}
    for i = 1, n do r[i] = t[i] end
    table.sort(r, function(a, b) return fn(a) < fn(b) end)
    return r
end

-- sortedByDescending: returns a sorted copy keyed by fn(element) descending.
function ktox_sortedByDescending(t, fn)
    local n = #t
    local r = {}
    for i = 1, n do r[i] = t[i] end
    table.sort(r, function(a, b) return fn(a) > fn(b) end)
    return r
end

-- -------------------------------------------------------------------------
-- Grouping / association
-- -------------------------------------------------------------------------

-- groupBy: groups elements into a table of lists keyed by fn(element).
function ktox_groupBy(t, fn)
    local r = {}
    for i = 1, #t do
        local v = t[i]; local k = fn(v)
        local g = r[k]
        if g == nil then g = {}; r[k] = g end
        g[#g + 1] = v
    end
    return r
end

-- associateBy: creates a table mapping fn(element) → element.
function ktox_associateBy(t, fn)
    local r = {}
    for i = 1, #t do local v = t[i]; r[fn(v)] = v end
    return r
end

-- zip: pairs elements from two sequences up to the shorter length.
-- Optional fn(a, b) transforms each pair; otherwise returns {a, b} tables.
function ktox_zip(t1, t2, fn)
    local n = math.min(#t1, #t2)
    local r = {}
    if fn == nil then
        for i = 1, n do r[i] = {t1[i], t2[i]} end
    else
        for i = 1, n do r[i] = fn(t1[i], t2[i]) end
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

-- plus: concatenates two sequences, appends a scalar to a list, or merges maps.
-- • list + list   → concatenated list
-- • list + scalar → list with scalar appended
-- • map  + map    → merged map (right-hand entries win)
-- • map  + pair   → map with the pair {key, value} inserted
function ktox_plus(t1, t2)
    if type(t2) ~= "table" then
        -- List + scalar: append element.
        local n = #t1
        local r = {}
        for i = 1, n do r[i] = t1[i] end
        r[n + 1] = t2
        return r
    end
    if #t1 == 0 and next(t1) ~= nil then
        -- t1 is a non-empty map (string-keyed, no numeric index 1).
        local r = {}
        for k, v in pairs(t1) do r[k] = v end
        if #t2 > 0 then
            -- t2 is a Pair represented as {key, value}.
            r[t2[1]] = t2[2]
        else
            -- t2 is another map.
            for k, v in pairs(t2) do r[k] = v end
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
function ktox_mapPlus(m1, m2)
    local r = {}
    for k, v in pairs(m1) do r[k] = v end
    if #m2 > 0 then
        -- m2 is a Pair represented as {key, value}.
        r[m2[1]] = m2[2]
    else
        -- m2 is another map.
        for k, v in pairs(m2) do r[k] = v end
    end
    return r
end

-- minus: removes an element from a list or a key from a map.
-- • list - scalar → new list with all occurrences of scalar removed
-- • map  - key    → new map without the given key
function ktox_minus(t, elem)
    if #t == 0 then
        -- Map: remove key.
        local r = {}
        for k, v in pairs(t) do
            if k ~= elem then r[k] = v end
        end
        return r
    end
    -- List: remove all occurrences of elem.
    local r, n = {}, 0
    for i = 1, #t do
        local v = t[i]
        if v ~= elem then n = n + 1; r[n] = v end
    end
    return r
end

-- take: returns the first n elements.
function ktox_take(t, n)
    local len = math.min(n, #t)
    local r = {}
    for i = 1, len do r[i] = t[i] end
    return r
end

-- drop: returns all elements after the first n.
function ktox_drop(t, n)
    local r, j = {}, 0
    for i = n + 1, #t do j = j + 1; r[j] = t[i] end
    return r
end

-- joinToString: joins elements to a string with optional separator and transform.
function ktox_joinToString(t, separator, fn)
    if separator == nil then separator = ", " end
    local n = #t
    local parts = {}
    if fn == nil then
        for i = 1, n do parts[i] = tostring(t[i]) end
    else
        for i = 1, n do parts[i] = tostring(fn(t[i])) end
    end
    return table.concat(parts, separator)
end

-- -------------------------------------------------------------------------
-- Map / table-as-dictionary
-- -------------------------------------------------------------------------

-- containsKey: true if the map has a non-nil value for key.
function ktox_containsKey(m, key)
    return m[key] ~= nil
end

-- containsValue: true if any value in the map equals value.
function ktox_containsValue(m, value)
    for _, v in pairs(m) do
        if v == value then return true end
    end
    return false
end

-- getOrDefault: returns m[key] when present, otherwise default.
function ktox_getOrDefault(m, key, default)
    local v = m[key]
    if v ~= nil then return v end
    return default
end

-- getOrElse: returns m[key] when present, otherwise the result of fn().
function ktox_getOrElse(m, key, fn)
    local v = m[key]
    if v ~= nil then return v end
    return fn()
end

-- mapValues: creates a new map with the same keys but fn(key, value) as values.
function ktox_mapValues(m, fn)
    local r = {}
    for k, v in pairs(m) do r[k] = fn(k, v) end
    return r
end

-- mapKeys: creates a new map with fn(key, value) as keys and the same values.
function ktox_mapKeys(m, fn)
    local r = {}
    for k, v in pairs(m) do r[fn(k, v)] = v end
    return r
end

-- filterKeys: keeps only entries where fn(key) is truthy.
function ktox_filterKeys(m, fn)
    local r = {}
    for k, v in pairs(m) do
        if fn(k) then r[k] = v end
    end
    return r
end

-- filterValues: keeps only entries where fn(value) is truthy.
function ktox_filterValues(m, fn)
    local r = {}
    for k, v in pairs(m) do
        if fn(v) then r[k] = v end
    end
    return r
end

-- toMap: returns a shallow copy of the map table.
function ktox_toMap(m)
    local r = {}
    for k, v in pairs(m) do r[k] = v end
    return r
end

-- keys: returns an array of the map's keys.
function ktox_keys(m)
    local r, n = {}, 0
    for k in pairs(m) do n = n + 1; r[n] = k end
    return r
end

-- values: returns an array of the map's values.
function ktox_values(m)
    local r, n = {}, 0
    for _, v in pairs(m) do n = n + 1; r[n] = v end
    return r
end

-- entries: returns an array of {key, value} pairs.
function ktox_entries(m)
    local r, n = {}, 0
    for k, v in pairs(m) do n = n + 1; r[n] = {k, v} end
    return r
end

-- -------------------------------------------------------------------------
-- Map / table-as-dictionary – functional programming
-- -------------------------------------------------------------------------

-- mapForEach: calls fn(key, value) for each map entry.
function ktox_mapForEach(m, fn)
    for k, v in pairs(m) do fn(k, v) end
end

-- mapFilter: returns a new map keeping entries where fn(key, value) is truthy.
function ktox_mapFilter(m, fn)
    local r = {}
    for k, v in pairs(m) do
        if fn(k, v) then r[k] = v end
    end
    return r
end

-- mapTransform: collects fn(key, value) results into a list.
function ktox_mapTransform(m, fn)
    local r, n = {}, 0
    for k, v in pairs(m) do n = n + 1; r[n] = fn(k, v) end
    return r
end

-- mapFlatMap: flat-maps fn(key, value) → list into a single list.
function ktox_mapFlatMap(m, fn)
    local r, n = {}, 0
    for k, v in pairs(m) do
        local inner = fn(k, v)
        for i = 1, #inner do n = n + 1; r[n] = inner[i] end
    end
    return r
end

-- mapAny: true if fn(key, value) is truthy for at least one entry.
function ktox_mapAny(m, fn)
    for k, v in pairs(m) do if fn(k, v) then return true end end
    return false
end

-- mapAll: true if fn(key, value) is truthy for every entry.
function ktox_mapAll(m, fn)
    for k, v in pairs(m) do if not fn(k, v) then return false end end
    return true
end

-- mapNone: true if fn(key, value) is falsy for every entry.
function ktox_mapNone(m, fn)
    for k, v in pairs(m) do if fn(k, v) then return false end end
    return true
end

-- mapCount: number of entries, or number where fn(key, value) is truthy.
function ktox_mapCount(m, fn)
    local n = 0
    if fn == nil then
        for _ in pairs(m) do n = n + 1 end
    else
        for k, v in pairs(m) do if fn(k, v) then n = n + 1 end end
    end
    return n
end

-- isEmpty: true when the map has no entries.
function ktox_isEmpty(m)
    return next(m) == nil
end

-- isNotEmpty: true when the map has at least one entry.
function ktox_isNotEmpty(m)
    return next(m) ~= nil
end

-- isNullOrEmpty: true when t is nil or has no elements / entries.
-- Works for both sequences (lists) and string-keyed maps.
function ktox_isNullOrEmpty(t)
    if t == nil then return true end
    return next(t) == nil
end

-- putAll: copies all entries from other into m (mutating).
function ktox_putAll(m, other)
    for k, v in pairs(other) do m[k] = v end
end

-- getOrPut: returns m[key] when present; otherwise calls fn(), stores the
-- result under key, and returns it.
function ktox_getOrPut(m, key, fn)
    local v = m[key]
    if v ~= nil then return v end
    v = fn()
    m[key] = v
    return v
end

-- -------------------------------------------------------------------------
-- String functions
-- -------------------------------------------------------------------------

-- matches: returns true if the entire string s matches the Lua pattern p.
-- Corresponds to Kotlin's String.matches(Regex) / infix `matches`.
function ktox_matches(s, p)
    return string.match(s, "^" .. p .. "$") ~= nil
end

