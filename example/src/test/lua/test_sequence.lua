-- test_sequence.lua
-- Runtime tests for the KtoxSequence lazy generator-based sequence.
-- Each KtoxSequence wraps a generator factory; intermediate operations compose
-- factories without touching data; terminal operations pull elements one-at-a-time.

require("ktox-lib")
ktox_require("ktox_sequence")  -- loads KtoxSequence and installs the dispatch patches
ktox_require("features/SequenceDemo")

local seq = KtoxSequence.of

-- -------------------------------------------------------------------------
-- Intermediate operations
-- -------------------------------------------------------------------------

ktox_test("filter keeps only matching elements", function()
    local result = seq({1, 2, 3, 4, 5}):filter(function(it) return it % 2 == 0 end):toList()
    ktox_assert_eq(#result, 2)
    ktox_assert_eq(result[1], 2)
    ktox_assert_eq(result[2], 4)
end)

ktox_test("map transforms each element", function()
    local result = seq({1, 2, 3}):map(function(it) return it * 10 end):toList()
    ktox_assert_eq(result[1], 10)
    ktox_assert_eq(result[2], 20)
    ktox_assert_eq(result[3], 30)
end)

ktox_test("filter then map compose lazily", function()
    local result = seq({1, 2, 3, 4, 5, 6})
        :filter(function(it) return it % 2 == 0 end)
        :map(function(it) return it * 100 end)
        :toList()
    ktox_assert_eq(#result, 3)
    ktox_assert_eq(result[1], 200)
    ktox_assert_eq(result[2], 400)
    ktox_assert_eq(result[3], 600)
end)

ktox_test("take stops after n elements", function()
    local result = seq({10, 20, 30, 40, 50}):take(3):toList()
    ktox_assert_eq(#result, 3)
    ktox_assert_eq(result[1], 10)
    ktox_assert_eq(result[2], 20)
    ktox_assert_eq(result[3], 30)
end)

ktox_test("take does not over-consume (short-circuit)", function()
    local consumed = 0
    local result = seq({1, 2, 3, 4, 5})
        :onEach(function() consumed = consumed + 1 end)
        :take(2)
        :toList()
    ktox_assert_eq(#result, 2)
    -- At most 2 elements should have been consumed
    ktox_assert_eq(consumed, 2)
end)

ktox_test("filter then take stops early", function()
    local consumed = 0
    -- Source has 100 elements; filter keeps even ones; take(2) should stop after finding 2
    local source = {}
    for i = 1, 100 do source[i] = i end
    local result = seq(source)
        :onEach(function() consumed = consumed + 1 end)
        :filter(function(it) return it % 2 == 0 end)
        :take(2)
        :toList()
    ktox_assert_eq(result[1], 2)
    ktox_assert_eq(result[2], 4)
    -- Should only have consumed up to element 4 (not all 100)
    ktox_assert_true(consumed <= 4, "should short-circuit after finding 2 matching elements")
end)

ktox_test("drop skips first n elements", function()
    local result = seq({10, 20, 30, 40}):drop(2):toList()
    ktox_assert_eq(#result, 2)
    ktox_assert_eq(result[1], 30)
    ktox_assert_eq(result[2], 40)
end)

ktox_test("takeWhile stops on first non-matching element", function()
    local result = seq({1, 2, 3, 10, 4, 5}):takeWhile(function(it) return it < 5 end):toList()
    ktox_assert_eq(#result, 3)
    ktox_assert_eq(result[1], 1)
    ktox_assert_eq(result[3], 3)
end)

ktox_test("dropWhile skips leading matching elements", function()
    local result = seq({1, 2, 3, 4, 1, 2}):dropWhile(function(it) return it < 3 end):toList()
    ktox_assert_eq(result[1], 3)
    ktox_assert_eq(result[4], 2)
end)

ktox_test("distinct removes duplicate elements", function()
    local result = seq({1, 2, 1, 3, 2, 4}):distinct():toList()
    ktox_assert_eq(#result, 4)
    ktox_assert_eq(result[1], 1)
    ktox_assert_eq(result[2], 2)
    ktox_assert_eq(result[3], 3)
    ktox_assert_eq(result[4], 4)
end)

ktox_test("sorted returns elements in ascending order", function()
    local result = seq({3, 1, 4, 1, 5, 9, 2}):sorted():toList()
    ktox_assert_eq(result[1], 1)
    ktox_assert_eq(result[2], 1)
    ktox_assert_eq(result[3], 2)
    ktox_assert_eq(result[7], 9)
end)

ktox_test("reversed emits elements in reverse order", function()
    local result = seq({1, 2, 3}):reversed():toList()
    ktox_assert_eq(result[1], 3)
    ktox_assert_eq(result[2], 2)
    ktox_assert_eq(result[3], 1)
end)

ktox_test("flatMap flattens each mapped result", function()
    local result = seq({1, 2, 3}):flatMap(function(it) return {it, it * 10} end):toList()
    ktox_assert_eq(#result, 6)
    ktox_assert_eq(result[1], 1)
    ktox_assert_eq(result[2], 10)
    ktox_assert_eq(result[3], 2)
    ktox_assert_eq(result[4], 20)
end)

ktox_test("flatten flattens a sequence of lists", function()
    local result = seq({{1, 2}, {3}, {4, 5}}):flatten():toList()
    ktox_assert_eq(#result, 5)
    ktox_assert_eq(result[1], 1)
    ktox_assert_eq(result[5], 5)
end)

ktox_test("mapNotNull skips nil-returning lambdas", function()
    local result = seq({1, 2, 3, 4}):mapNotNull(function(it)
        if it % 2 == 0 then return it * 10 end
    end):toList()
    ktox_assert_eq(#result, 2)
    ktox_assert_eq(result[1], 20)
    ktox_assert_eq(result[2], 40)
end)

ktox_test("onEach passes elements through and runs side effect", function()
    local seen = {}
    local result = seq({1, 2, 3}):onEach(function(it) seen[#seen + 1] = it end):map(function(it) return it * 2 end):toList()
    ktox_assert_eq(result[1], 2)
    ktox_assert_eq(result[3], 6)
    ktox_assert_eq(#seen, 3)
    ktox_assert_eq(seen[1], 1)
end)

ktox_test("chunked groups elements into sub-lists", function()
    local result = seq({1, 2, 3, 4, 5}):chunked(2):toList()
    ktox_assert_eq(#result, 3)
    ktox_assert_eq(result[1][1], 1)
    ktox_assert_eq(result[1][2], 2)
    ktox_assert_eq(result[3][1], 5)
end)

ktox_test("runningFold emits accumulations including initial value", function()
    local result = seq({1, 2, 3}):runningFold(0, function(acc, v) return acc + v end):toList()
    ktox_assert_eq(#result, 4)
    ktox_assert_eq(result[1], 0)
    ktox_assert_eq(result[2], 1)
    ktox_assert_eq(result[3], 3)
    ktox_assert_eq(result[4], 6)
end)

ktox_test("withIndex emits index-value pairs", function()
    local result = seq({"a", "b", "c"}):withIndex():toList()
    ktox_assert_eq(result[1].index, 0)
    ktox_assert_eq(result[1].value, "a")
    ktox_assert_eq(result[3].index, 2)
end)

ktox_test("zipWithNext pairs adjacent elements", function()
    local result = seq({1, 2, 3, 4}):zipWithNext():toList()
    ktox_assert_eq(#result, 3)
    ktox_assert_eq(result[1][1], 1)
    ktox_assert_eq(result[1][2], 2)
    ktox_assert_eq(result[3][1], 3)
    ktox_assert_eq(result[3][2], 4)
end)

-- -------------------------------------------------------------------------
-- Terminal operations
-- -------------------------------------------------------------------------

ktox_test("toList materialises all elements", function()
    local result = seq({7, 8, 9}):toList()
    ktox_assert_eq(#result, 3)
    ktox_assert_eq(result[1], 7)
end)

ktox_test("forEach visits every element", function()
    local sum = 0
    seq({1, 2, 3, 4, 5}):forEach(function(it) sum = sum + it end)
    ktox_assert_eq(sum, 15)
end)

ktox_test("fold accumulates with initial value", function()
    local result = seq({1, 2, 3, 4}):fold(0, function(acc, v) return acc + v end)
    ktox_assert_eq(result, 10)
end)

ktox_test("reduce accumulates without initial value", function()
    local result = seq({1, 2, 3, 4}):reduce(function(acc, v) return acc + v end)
    ktox_assert_eq(result, 10)
end)

ktox_test("any returns true when predicate matches (short-circuit)", function()
    local consumed = 0
    local result = seq({1, 2, 3, 4, 5})
        :onEach(function() consumed = consumed + 1 end)
        :any(function(it) return it == 3 end)
    ktox_assert_true(result)
    -- Should stop after consuming up to element 3
    ktox_assert_true(consumed <= 3, "any should short-circuit")
end)

ktox_test("any returns false when no element matches", function()
    ktox_assert_false(seq({1, 3, 5}):any(function(it) return it % 2 == 0 end))
end)

ktox_test("all returns true when all elements match", function()
    ktox_assert_true(seq({2, 4, 6}):all(function(it) return it % 2 == 0 end))
end)

ktox_test("all returns false and stops early on first mismatch", function()
    local consumed = 0
    local result = seq({2, 3, 4, 6})
        :onEach(function() consumed = consumed + 1 end)
        :all(function(it) return it % 2 == 0 end)
    ktox_assert_false(result)
    ktox_assert_eq(consumed, 2)  -- stops after seeing 3
end)

ktox_test("none returns true when no element matches", function()
    ktox_assert_true(seq({1, 3, 5}):none(function(it) return it % 2 == 0 end))
end)

ktox_test("count counts matching elements", function()
    ktox_assert_eq(seq({1, 2, 3, 4, 5}):count(function(it) return it % 2 == 0 end), 2)
end)

ktox_test("count without predicate counts all elements", function()
    ktox_assert_eq(seq({10, 20, 30}):count(), 3)
end)

ktox_test("sum returns sum of all elements", function()
    ktox_assert_eq(seq({1, 2, 3, 4, 5}):sum(), 15)
end)

ktox_test("sumOf returns sum of projected values", function()
    ktox_assert_eq(seq({1, 2, 3}):sumOf(function(it) return it * 2 end), 12)
end)

ktox_test("min returns minimum element", function()
    ktox_assert_eq(seq({5, 1, 3, 2, 4}):min(), 1)
end)

ktox_test("max returns maximum element", function()
    ktox_assert_eq(seq({5, 1, 3, 2, 4}):max(), 5)
end)

ktox_test("find returns first matching element (short-circuit)", function()
    local consumed = 0
    local result = seq({1, 2, 3, 4, 5})
        :onEach(function() consumed = consumed + 1 end)
        :find(function(it) return it > 2 end)
    ktox_assert_eq(result, 3)
    ktox_assert_eq(consumed, 3)
end)

ktox_test("find returns nil when no element matches", function()
    ktox_assert_nil(seq({1, 2, 3}):find(function(it) return it > 10 end))
end)

ktox_test("first returns first element without predicate", function()
    ktox_assert_eq(seq({10, 20, 30}):first(), 10)
end)

ktox_test("first with predicate returns first matching element", function()
    ktox_assert_eq(seq({1, 2, 3, 4}):first(function(it) return it > 2 end), 3)
end)

ktox_test("contains returns true when element is present (short-circuit)", function()
    ktox_assert_true(seq({1, 2, 3}):contains(2))
end)

ktox_test("contains returns false when element is absent", function()
    ktox_assert_false(seq({1, 2, 3}):contains(99))
end)

ktox_test("groupBy groups elements by key", function()
    local result = seq({1, 2, 3, 4, 5, 6}):groupBy(function(it) return it % 3 end)
    ktox_assert_eq(result[0][1], 3)
    ktox_assert_eq(result[0][2], 6)
    ktox_assert_eq(result[1][1], 1)
    ktox_assert_eq(result[2][1], 2)
end)

ktox_test("associateWith builds key-to-value map", function()
    local result = seq({"a", "bb", "ccc"}):associateWith(function(s) return #s end)
    ktox_assert_eq(result["a"], 1)
    ktox_assert_eq(result["bb"], 2)
    ktox_assert_eq(result["ccc"], 3)
end)

ktox_test("toSet removes duplicates", function()
    local result = seq({1, 2, 1, 3, 2}):toSet()
    ktox_assert_true(result[1])
    ktox_assert_true(result[2])
    ktox_assert_true(result[3])
end)

ktox_test("partition splits into two lists", function()
    local result = seq({1, 2, 3, 4, 5}):partition(function(it) return it % 2 == 0 end)
    ktox_assert_eq(result[1][1], 2)
    ktox_assert_eq(result[1][2], 4)
    ktox_assert_eq(result[2][1], 1)
end)

ktox_test("asSequence on a sequence returns itself", function()
    local s = seq({1, 2, 3})
    ktox_assert_true(s:asSequence() == s)
end)

-- -------------------------------------------------------------------------
-- Dispatch patch tests: verify ktox_XXX standalone helpers delegate to
-- KtoxSequence methods when their first argument is a KtoxSequence.
-- -------------------------------------------------------------------------

ktox_test("ktox_filter dispatches to sequence filter", function()
    local s = seq({1, 2, 3, 4})
    local result = ktox_filter(s, function(it) return it % 2 == 0 end)
    -- result is a KtoxSequence (lazy); materialise it
    if getmetatable(result) == KtoxSequence then result = result:toList() end
    ktox_assert_eq(result[1], 2)
    ktox_assert_eq(result[2], 4)
end)

ktox_test("ktox_map dispatches to sequence map", function()
    local s = seq({1, 2, 3})
    local result = ktox_map(s, function(it) return it * 10 end)
    if getmetatable(result) == KtoxSequence then result = result:toList() end
    ktox_assert_eq(result[1], 10)
    ktox_assert_eq(result[3], 30)
end)

ktox_test("ktox_toList dispatches to sequence toList", function()
    local s = seq({7, 8, 9})
    local result = ktox_toList(s)
    ktox_assert_eq(#result, 3)
    ktox_assert_eq(result[1], 7)
end)

ktox_test("ktox_any dispatches to sequence any (short-circuit)", function()
    local consumed = 0
    local s = seq({1, 2, 3, 4, 5}):onEach(function() consumed = consumed + 1 end)
    ktox_assert_true(ktox_any(s, function(it) return it == 2 end))
    ktox_assert_eq(consumed, 2)
end)

ktox_test("ktox_take dispatches to sequence take", function()
    local s = seq({10, 20, 30, 40, 50})
    local result = ktox_toList(ktox_take(s, 3))
    ktox_assert_eq(#result, 3)
    ktox_assert_eq(result[3], 30)
end)

ktox_test("end-to-end: standalone helpers dispatch to sequence methods via patch table", function()
    -- The _patch() table in ktox_sequence.lua still routes standalone ktox_XXX calls to
    -- KtoxSequence methods when the first argument is a sequence.  This keeps backward
    -- compatibility and is exercised here to ensure the patch remains intact.
    local t = {1, 2, 3, 4, 5, 6}
    local result = ktox_toList(ktox_map(ktox_filter(ktox_asSequence(t), function(it)
        return it % 2 == 0
    end), function(it)
        return it * 10
    end))
    ktox_assert_eq(#result, 3)
    ktox_assert_eq(result[1], 20)
    ktox_assert_eq(result[2], 40)
    ktox_assert_eq(result[3], 60)
end)

-- -------------------------------------------------------------------------
-- End-to-end tests: transpiled Kotlin code using .asSequence()
-- These validate the full pipeline from SequenceDemo.kt → Lua output
-- -------------------------------------------------------------------------

ktox_test("demoSequenceFilterMapTake returns 120 (filter+map+take+fold chain)", function()
    ktox_assert_eq(demoSequenceFilterMapTake(), 120)
end)

ktox_test("demoSequenceShortCircuit returns 3 (any + all + none)", function()
    ktox_assert_eq(demoSequenceShortCircuit(), 3)
end)

ktox_test("demoSequenceDistinctSorted returns 6 (distinct+sorted+fold)", function()
    ktox_assert_eq(demoSequenceDistinctSorted(), 6)
end)

ktox_test("demoSequenceOf returns 12 (sequenceOf + filter+map+fold)", function()
    ktox_assert_eq(demoSequenceOf(), 12)
end)

ktox_test("demoGenerateSequence returns 15 (generateSequence 1..5 fold)", function()
    ktox_assert_eq(demoGenerateSequence(), 15)
end)

ktox_test("demoSequencePlusElement returns 21 (plusElement appends element)", function()
    ktox_assert_eq(demoSequencePlusElement(), 21)
end)

ktox_test("demoSequenceMinusElement returns 12 (minusElement removes first 3)", function()
    ktox_assert_eq(demoSequenceMinusElement(), 12)
end)

-- -------------------------------------------------------------------------
-- Unit tests: generateSequence
-- -------------------------------------------------------------------------

ktox_test("generateSequence with seed value produces finite sequence", function()
    ktox_require("ktox_sequence")
    local result = ktox_generateSequence(1, function(it)
        if it < 5 then return it + 1 else return nil end
    end):toList()
    ktox_assert_eq(#result, 5)
    ktox_assert_eq(result[1], 1)
    ktox_assert_eq(result[5], 5)
end)

ktox_test("generateSequence with seed function produces finite sequence", function()
    ktox_require("ktox_sequence")
    local n = 0
    local result = ktox_generateSequence(function()
        n = n + 1
        return n <= 3 and n or nil
    end, function(it)
        n = n + 1
        return n <= 3 and n or nil
    end):toList()
    -- seed fn returns 1 (n=1); then nextFn(1): n=2 returns 2; nextFn(2): n=3 returns 3; nextFn(3): n=4 returns nil
    ktox_assert_eq(result[1], 1)
end)

ktox_test("generateSequence take(5) limits an infinite sequence", function()
    ktox_require("ktox_sequence")
    local result = ktox_generateSequence(1, function(it) return it + 1 end):take(5):toList()
    ktox_assert_eq(#result, 5)
    ktox_assert_eq(result[1], 1)
    ktox_assert_eq(result[5], 5)
end)

-- -------------------------------------------------------------------------
-- Unit tests: sequenceOf / emptySequence
-- -------------------------------------------------------------------------

ktox_test("ktox_asSequence({}) produces empty sequence (emptySequence pattern)", function()
    ktox_require("ktox_sequence")
    local result = ktox_asSequence({}):toList()
    ktox_assert_eq(#result, 0)
end)

ktox_test("ktox_asSequence with literal values (sequenceOf pattern)", function()
    ktox_require("ktox_sequence")
    local result = ktox_asSequence({10, 20, 30}):filter(function(it) return it > 15 end):toList()
    ktox_assert_eq(#result, 2)
    ktox_assert_eq(result[1], 20)
    ktox_assert_eq(result[2], 30)
end)

-- -------------------------------------------------------------------------
-- Unit tests: plusElement / minusElement / isNullOrEmpty on sequences
-- -------------------------------------------------------------------------

ktox_test("sequence plusElement appends single element", function()
    ktox_require("ktox_sequence")
    local result = ktox_asSequence({1, 2, 3}):plusElement(4):toList()
    ktox_assert_eq(#result, 4)
    ktox_assert_eq(result[4], 4)
end)

ktox_test("sequence minusElement removes first occurrence", function()
    ktox_require("ktox_sequence")
    local result = ktox_asSequence({1, 2, 3, 2, 4}):minusElement(2):toList()
    ktox_assert_eq(#result, 4)
    ktox_assert_eq(result[1], 1)
    ktox_assert_eq(result[2], 3)  -- 2 removed
    ktox_assert_eq(result[3], 2)  -- second 2 kept
    ktox_assert_eq(result[4], 4)
end)

ktox_test("sequence isNullOrEmpty returns false for non-empty sequence", function()
    ktox_require("ktox_sequence")
    local seq = ktox_asSequence({1, 2, 3})
    ktox_assert_eq(seq:isNullOrEmpty(), false)
end)

ktox_test("sequence isNullOrEmpty returns true for empty sequence", function()
    ktox_require("ktox_sequence")
    local seq = ktox_asSequence({})
    ktox_assert_eq(seq:isNullOrEmpty(), true)
end)
