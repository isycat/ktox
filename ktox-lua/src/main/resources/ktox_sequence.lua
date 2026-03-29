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
                if type(v) == "table" and getmetatable(v) == cls then return v end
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
                inner = fn(v); inner_i = 0; inner_n = #inner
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
                inner = fn(idx, v); idx = idx + 1; inner_i = 0; inner_n = #inner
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
                inner = v; inner_i = 0; inner_n = #inner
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

function KtoxSequence:sorted()
    local up = self._gen
    return _seq(function()
        local t = _drain(up())
        table.sort(t)
        return _tgen(t)
    end)
end

function KtoxSequence:sortedDescending()
    local up = self._gen
    return _seq(function()
        local t = _drain(up())
        table.sort(t, function(a, b) return a > b end)
        return _tgen(t)
    end)
end

function KtoxSequence:sortedBy(fn)
    local up = self._gen
    return _seq(function()
        local t = _drain(up())
        table.sort(t, function(a, b) return fn(a) < fn(b) end)
        return _tgen(t)
    end)
end

function KtoxSequence:sortedByDescending(fn)
    local up = self._gen
    return _seq(function()
        local t = _drain(up())
        table.sort(t, function(a, b) return fn(a) > fn(b) end)
        return _tgen(t)
    end)
end

function KtoxSequence:sortedWith(cmp)
    local up = self._gen
    return _seq(function()
        local t = _drain(up())
        table.sort(t, cmp)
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

function KtoxSequence:minus(elem)
    local up = self._gen
    return _seq(function()
        local gen = up()
        local removed = false
        return function()
            while true do
                local v = gen()
                if v == nil then return nil end
                if not removed and v == elem then removed = true
                else return v end
            end
        end
    end)
end

function KtoxSequence:constrainOnce()
    -- The generator protocol is inherently single-use; this is a no-op.
    return self
end

-- chunked: groups elements into sub-lists of at most `size`.
function KtoxSequence:chunked(size)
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
            return chunk
        end
    end)
end

-- windowed: needs the whole buffer to compute windows correctly.
function KtoxSequence:windowed(size, step, partialWindows)
    local up = self._gen
    step = step or 1
    if partialWindows == nil then partialWindows = false end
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
            local r = fn and fn(prev, cur) or {prev, cur}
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
            local r = {index = i, value = v}; i = i + 1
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
    local result = {}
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
    local result = {}
    local v = gen()
    while v ~= nil do
        local pair = fn(v); result[pair[1]] = pair[2]
        v = gen()
    end
    return result
end

function KtoxSequence:associateBy(fn)
    local gen = self._gen()
    local result = {}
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
    local result = {}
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
            return fn and fn(v1, v2) or {v1, v2}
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

function KtoxSequence:joinToString(separator, fn)
    return ktox_joinToString(_drain(self._gen()), separator, fn)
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
        if type(v) == "table" and getmetatable(v) == cls then n = n + 1; dst[n] = v end
        v = gen()
    end
    return dst
end
