-- ktox_sequence.lua
-- KtoxSequence: lazy, chainable sequence for ktox Lua runtime.
--
-- Provides the same chaining API as Kotlin sequences: intermediate operations
-- (filter, map, …) build a deferred operation chain; terminal operations
-- (toList, forEach, fold, …) materialise the chain in a single pass.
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
-- defined in ktox-lib and remain available for direct use in transpiled code.

if _G.ktox_sequence_loaded then return end
_G.ktox_sequence_loaded = true

require("ktox-lib")

-- -------------------------------------------------------------------------
-- KtoxSequence metatype
-- -------------------------------------------------------------------------

local KtoxSequence = {}
KtoxSequence.__index = KtoxSequence

-- Internal: create a new sequence with the given source table and operation queue.
local function _seq(source, ops)
    return setmetatable({_source = source, _ops = ops or {}}, KtoxSequence)
end

-- Internal: push a new lazy operation onto the chain and return a new sequence.
local function _push(seq, op)
    local ops = {}
    for i = 1, #seq._ops do ops[i] = seq._ops[i] end
    ops[#ops + 1] = op
    return _seq(seq._source, ops)
end

-- Internal: run all deferred operations on the source and return the result list.
function KtoxSequence:_materialize()
    local t = self._source
    for _, op in ipairs(self._ops) do t = op(t) end
    return t
end

-- -------------------------------------------------------------------------
-- Factory
-- -------------------------------------------------------------------------

--- Creates a KtoxSequence wrapping the given table.
function KtoxSequence.of(t)
    return _seq(t, {})
end

-- Make KtoxSequence globally available so ktox_asSequence (in ktox-lib) can find it.
_G.KtoxSequence = KtoxSequence

-- -------------------------------------------------------------------------
-- Intermediate operations (each returns a new KtoxSequence)
-- -------------------------------------------------------------------------

function KtoxSequence:filter(fn)
    return _push(self, function(t) return ktox_filter(t, fn) end)
end

function KtoxSequence:filterNot(fn)
    return _push(self, function(t) return ktox_filterNot(t, fn) end)
end

function KtoxSequence:filterNotNull()
    return _push(self, function(t) return ktox_filterNotNull(t) end)
end

function KtoxSequence:filterIndexed(fn)
    return _push(self, function(t) return ktox_filterIndexed(t, fn) end)
end

function KtoxSequence:filterIsInstance(cls)
    return _push(self, function(t) return ktox_filterIsInstance(t, cls) end)
end

function KtoxSequence:map(fn)
    return _push(self, function(t) return ktox_map(t, fn) end)
end

function KtoxSequence:mapNotNull(fn)
    return _push(self, function(t) return ktox_mapNotNull(t, fn) end)
end

function KtoxSequence:mapIndexed(fn)
    return _push(self, function(t) return ktox_mapIndexed(t, fn) end)
end

function KtoxSequence:mapIndexedNotNull(fn)
    return _push(self, function(t) return ktox_mapIndexedNotNull(t, fn) end)
end

function KtoxSequence:flatMap(fn)
    return _push(self, function(t) return ktox_flatMap(t, fn) end)
end

function KtoxSequence:flatMapIndexed(fn)
    return _push(self, function(t) return ktox_flatMapIndexed(t, fn) end)
end

function KtoxSequence:flatten()
    return _push(self, function(t) return ktox_flatten(t) end)
end

function KtoxSequence:take(n)
    return _push(self, function(t) return ktox_take(t, n) end)
end

function KtoxSequence:takeWhile(fn)
    return _push(self, function(t) return ktox_takeWhile(t, fn) end)
end

function KtoxSequence:drop(n)
    return _push(self, function(t) return ktox_drop(t, n) end)
end

function KtoxSequence:dropWhile(fn)
    return _push(self, function(t) return ktox_dropWhile(t, fn) end)
end

function KtoxSequence:distinct()
    return _push(self, function(t) return ktox_distinct(t) end)
end

function KtoxSequence:distinctBy(fn)
    return _push(self, function(t) return ktox_distinctBy(t, fn) end)
end

function KtoxSequence:sorted()
    return _push(self, function(t) return ktox_sorted(t) end)
end

function KtoxSequence:sortedBy(fn)
    return _push(self, function(t) return ktox_sortedBy(t, fn) end)
end

function KtoxSequence:sortedByDescending(fn)
    return _push(self, function(t) return ktox_sortedByDescending(t, fn) end)
end

function KtoxSequence:sortedDescending()
    return _push(self, function(t) return ktox_sortedDescending(t) end)
end

function KtoxSequence:sortedWith(cmp)
    return _push(self, function(t) return ktox_sortedWith(t, cmp) end)
end

function KtoxSequence:reversed()
    return _push(self, function(t) return ktox_reversed(t) end)
end

function KtoxSequence:onEach(fn)
    return _push(self, function(t) return ktox_onEach(t, fn) end)
end

function KtoxSequence:onEachIndexed(fn)
    return _push(self, function(t) return ktox_onEachIndexed(t, fn) end)
end

function KtoxSequence:plus(other)
    return _push(self, function(t) return ktox_plus(t, other) end)
end

function KtoxSequence:minus(elem)
    return _push(self, function(t) return ktox_minus(t, elem) end)
end

function KtoxSequence:constrainOnce()
    return self  -- Kotlin's constrainOnce restricts iteration to once; not enforced in this eager Lua implementation
end

function KtoxSequence:chunked(size)
    return _push(self, function(t) return ktox_chunked(t, size) end)
end

function KtoxSequence:windowed(size, step, partialWindows)
    return _push(self, function(t) return ktox_windowed(t, size, step, partialWindows) end)
end

function KtoxSequence:zipWithNext(fn)
    return _push(self, function(t) return ktox_zipWithNext(t, fn) end)
end

function KtoxSequence:withIndex()
    return _push(self, function(t) return ktox_withIndex(t) end)
end

function KtoxSequence:runningFold(init, fn)
    return _push(self, function(t) return ktox_runningFold(t, init, fn) end)
end

function KtoxSequence:runningFoldIndexed(init, fn)
    return _push(self, function(t) return ktox_runningFoldIndexed(t, init, fn) end)
end

function KtoxSequence:runningReduce(fn)
    return _push(self, function(t) return ktox_runningReduce(t, fn) end)
end

function KtoxSequence:runningReduceIndexed(fn)
    return _push(self, function(t) return ktox_runningReduceIndexed(t, fn) end)
end

function KtoxSequence:scan(init, fn)
    return _push(self, function(t) return ktox_scan(t, init, fn) end)
end

function KtoxSequence:scanIndexed(init, fn)
    return _push(self, function(t) return ktox_scanIndexed(t, init, fn) end)
end

-- -------------------------------------------------------------------------
-- Terminal operations (materialise the chain and return a value)
-- -------------------------------------------------------------------------

function KtoxSequence:toList()
    return self:_materialize()
end

function KtoxSequence:toMutableList()
    return self:_materialize()
end

function KtoxSequence:toSet()
    return ktox_toSet(self:_materialize())
end

function KtoxSequence:toMutableSet()
    return ktox_toMutableSet(self:_materialize())
end

function KtoxSequence:toHashSet()
    return ktox_toHashSet(self:_materialize())
end

function KtoxSequence:toSortedSet()
    return ktox_toSortedSet(self:_materialize())
end

function KtoxSequence:toCollection(dst)
    return ktox_toCollection(self:_materialize(), dst)
end

function KtoxSequence:forEach(fn)
    ktox_forEach(self:_materialize(), fn)
end

function KtoxSequence:forEachIndexed(fn)
    ktox_forEachIndexed(self:_materialize(), fn)
end

function KtoxSequence:fold(init, fn)
    return ktox_fold(self:_materialize(), init, fn)
end

function KtoxSequence:foldIndexed(init, fn)
    return ktox_foldIndexed(self:_materialize(), init, fn)
end

function KtoxSequence:reduce(fn)
    return ktox_reduce(self:_materialize(), fn)
end

function KtoxSequence:reduceOrNull(fn)
    return ktox_reduceOrNull(self:_materialize(), fn)
end

function KtoxSequence:reduceIndexed(fn)
    return ktox_reduceIndexed(self:_materialize(), fn)
end

function KtoxSequence:reduceIndexedOrNull(fn)
    return ktox_reduceIndexedOrNull(self:_materialize(), fn)
end

function KtoxSequence:any(fn)
    return ktox_any(self:_materialize(), fn)
end

function KtoxSequence:all(fn)
    return ktox_all(self:_materialize(), fn)
end

function KtoxSequence:none(fn)
    return ktox_none(self:_materialize(), fn)
end

function KtoxSequence:count(fn)
    return ktox_count(self:_materialize(), fn)
end

function KtoxSequence:sum()
    return ktox_sum(self:_materialize())
end

function KtoxSequence:sumOf(fn)
    return ktox_sumOf(self:_materialize(), fn)
end

function KtoxSequence:sumBy(fn)
    return ktox_sumBy(self:_materialize(), fn)
end

function KtoxSequence:sumByDouble(fn)
    return ktox_sumByDouble(self:_materialize(), fn)
end

function KtoxSequence:average()
    return ktox_average(self:_materialize())
end

function KtoxSequence:min()
    return ktox_min(self:_materialize())
end

function KtoxSequence:minOrNull()
    return ktox_minOrNull(self:_materialize())
end

function KtoxSequence:max()
    return ktox_max(self:_materialize())
end

function KtoxSequence:maxOrNull()
    return ktox_maxOrNull(self:_materialize())
end

function KtoxSequence:minBy(fn)
    return ktox_minBy(self:_materialize(), fn)
end

function KtoxSequence:minByOrNull(fn)
    return ktox_minByOrNull(self:_materialize(), fn)
end

function KtoxSequence:maxBy(fn)
    return ktox_maxBy(self:_materialize(), fn)
end

function KtoxSequence:maxByOrNull(fn)
    return ktox_maxByOrNull(self:_materialize(), fn)
end

function KtoxSequence:minOf(fn)
    return ktox_minOf(self:_materialize(), fn)
end

function KtoxSequence:minOfOrNull(fn)
    return ktox_minOfOrNull(self:_materialize(), fn)
end

function KtoxSequence:maxOf(fn)
    return ktox_maxOf(self:_materialize(), fn)
end

function KtoxSequence:maxOfOrNull(fn)
    return ktox_maxOfOrNull(self:_materialize(), fn)
end

function KtoxSequence:minWith(cmp)
    return ktox_minWith(self:_materialize(), cmp)
end

function KtoxSequence:minWithOrNull(cmp)
    return ktox_minWithOrNull(self:_materialize(), cmp)
end

function KtoxSequence:maxWith(cmp)
    return ktox_maxWith(self:_materialize(), cmp)
end

function KtoxSequence:maxWithOrNull(cmp)
    return ktox_maxWithOrNull(self:_materialize(), cmp)
end

function KtoxSequence:minOfWith(cmp, fn)
    return ktox_minOfWith(self:_materialize(), cmp, fn)
end

function KtoxSequence:minOfWithOrNull(cmp, fn)
    return ktox_minOfWithOrNull(self:_materialize(), cmp, fn)
end

function KtoxSequence:maxOfWith(cmp, fn)
    return ktox_maxOfWith(self:_materialize(), cmp, fn)
end

function KtoxSequence:maxOfWithOrNull(cmp, fn)
    return ktox_maxOfWithOrNull(self:_materialize(), cmp, fn)
end

function KtoxSequence:find(fn)
    return ktox_find(self:_materialize(), fn)
end

function KtoxSequence:findLast(fn)
    return ktox_findLast(self:_materialize(), fn)
end

function KtoxSequence:first(fn)
    return ktox_first(self:_materialize(), fn)
end

function KtoxSequence:firstOrNull(fn)
    return ktox_firstOrNull(self:_materialize(), fn)
end

function KtoxSequence:firstNotNullOf(fn)
    return ktox_firstNotNullOf(self:_materialize(), fn)
end

function KtoxSequence:firstNotNullOfOrNull(fn)
    return ktox_firstNotNullOfOrNull(self:_materialize(), fn)
end

function KtoxSequence:last(fn)
    return ktox_last(self:_materialize(), fn)
end

function KtoxSequence:lastOrNull(fn)
    return ktox_lastOrNull(self:_materialize(), fn)
end

function KtoxSequence:single(fn)
    return ktox_single(self:_materialize(), fn)
end

function KtoxSequence:singleOrNull(fn)
    return ktox_singleOrNull(self:_materialize(), fn)
end

function KtoxSequence:contains(value)
    return ktox_contains(self:_materialize(), value)
end

function KtoxSequence:indexOf(value)
    return ktox_indexOf(self:_materialize(), value)
end

function KtoxSequence:indexOfFirst(fn)
    return ktox_indexOfFirst(self:_materialize(), fn)
end

function KtoxSequence:indexOfLast(fn)
    return ktox_indexOfLast(self:_materialize(), fn)
end

function KtoxSequence:lastIndexOf(value)
    return ktox_lastIndexOf(self:_materialize(), value)
end

function KtoxSequence:elementAt(index)
    return ktox_elementAt(self:_materialize(), index)
end

function KtoxSequence:elementAtOrElse(index, defaultFn)
    return ktox_elementAtOrElse(self:_materialize(), index, defaultFn)
end

function KtoxSequence:elementAtOrNull(index)
    return ktox_elementAtOrNull(self:_materialize(), index)
end

function KtoxSequence:groupBy(fn)
    return ktox_groupBy(self:_materialize(), fn)
end

function KtoxSequence:groupByTo(dst, fn)
    return ktox_groupByTo(self:_materialize(), dst, fn)
end

function KtoxSequence:groupingBy(fn)
    return ktox_groupingBy(self:_materialize(), fn)
end

function KtoxSequence:associate(fn)
    return ktox_associate(self:_materialize(), fn)
end

function KtoxSequence:associateBy(fn)
    return ktox_associateBy(self:_materialize(), fn)
end

function KtoxSequence:associateByTo(dst, fn)
    return ktox_associateByTo(self:_materialize(), dst, fn)
end

function KtoxSequence:associateTo(dst, fn)
    return ktox_associateTo(self:_materialize(), dst, fn)
end

function KtoxSequence:associateWith(fn)
    return ktox_associateWith(self:_materialize(), fn)
end

function KtoxSequence:associateWithTo(dst, fn)
    return ktox_associateWithTo(self:_materialize(), dst, fn)
end

function KtoxSequence:zip(other, fn)
    return ktox_zip(self:_materialize(), other, fn)
end

function KtoxSequence:unzip()
    return ktox_unzip(self:_materialize())
end

function KtoxSequence:joinToString(separator, fn)
    return ktox_joinToString(self:_materialize(), separator, fn)
end

function KtoxSequence:joinTo(buffer, separator, fn)
    return ktox_joinTo(self:_materialize(), buffer, separator, fn)
end

function KtoxSequence:partition(fn)
    return ktox_partition(self:_materialize(), fn)
end

function KtoxSequence:requireNoNulls()
    return ktox_requireNoNulls(self:_materialize())
end

function KtoxSequence:shuffled()
    return ktox_shuffled(self:_materialize())
end

function KtoxSequence:ifEmpty(defaultFn)
    return ktox_ifEmpty(self:_materialize(), defaultFn)
end

function KtoxSequence:orEmpty()
    return self:_materialize()
end

function KtoxSequence:asIterable()
    return self:_materialize()
end

function KtoxSequence:asSequence()
    return self
end

function KtoxSequence:mapTo(dst, fn)
    return ktox_mapTo(self:_materialize(), dst, fn)
end

function KtoxSequence:mapNotNullTo(dst, fn)
    return ktox_mapNotNullTo(self:_materialize(), dst, fn)
end

function KtoxSequence:mapIndexedTo(dst, fn)
    return ktox_mapIndexedTo(self:_materialize(), dst, fn)
end

function KtoxSequence:mapIndexedNotNullTo(dst, fn)
    return ktox_mapIndexedNotNullTo(self:_materialize(), dst, fn)
end

function KtoxSequence:flatMapTo(dst, fn)
    return ktox_flatMapTo(self:_materialize(), dst, fn)
end

function KtoxSequence:flatMapIndexedTo(dst, fn)
    return ktox_flatMapIndexedTo(self:_materialize(), dst, fn)
end

function KtoxSequence:filterTo(dst, fn)
    return ktox_filterTo(self:_materialize(), dst, fn)
end

function KtoxSequence:filterNotTo(dst, fn)
    return ktox_filterNotTo(self:_materialize(), dst, fn)
end

function KtoxSequence:filterNotNullTo(dst)
    return ktox_filterNotNullTo(self:_materialize(), dst)
end

function KtoxSequence:filterIndexedTo(dst, fn)
    return ktox_filterIndexedTo(self:_materialize(), dst, fn)
end

function KtoxSequence:filterIsInstanceTo(dst, cls)
    return ktox_filterIsInstanceTo(self:_materialize(), dst, cls)
end
