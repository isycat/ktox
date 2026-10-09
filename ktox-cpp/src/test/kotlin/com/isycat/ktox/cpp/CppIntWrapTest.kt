package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Int arithmetic WRAPS at 32 bits, EXECUTED under zig c++.
 *
 * The twin of LuaIntWrapTest. C++ is the backend that seemed fine: an int32_t happened to wrap. It happened to,
 * because signed overflow is UNDEFINED behaviour in C++ and an optimizer may assume it never occurs - so every Int
 * `+ - * /`, negation and step is computed in 64 bits and brought back into range arithmetically, which every
 * standard defines, and the compound forms bind the lvalue by reference so it is evaluated once.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppIntWrapTest {
    @Test
    fun `a sum, a difference and a product wrap`() {
        val max = Int.MAX_VALUE
        val min = Int.MIN_VALUE
        val a = 100000
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val max = Int.MAX_VALUE
                val min = Int.MIN_VALUE
                val a = 100000
                return "${'$'}{max + 1}|${'$'}{min - 1}|${'$'}{a * a}|${'$'}{max * max}|${'$'}{min * -1}|${'$'}{2 + 3}"
            }
            """,
            "${max + 1}|${min - 1}|${a * a}|${max * max}|${min * -1}|${2 + 3}",
        )
    }

    @Test
    fun `the one division and the one negation that wrap`() {
        val min = Int.MIN_VALUE
        val minus = -1
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val min = Int.MIN_VALUE
                val minus = -1
                return "${'$'}{min / minus}|${'$'}{-min}|${'$'}{7 / 2}|${'$'}{-7 / 2}"
            }
            """,
            "${min / minus}|${-min}|${7 / 2}|${-7 / 2}",
        )
    }

    @Test
    fun `a compound assignment and a step wrap what they store, evaluating the lvalue once`() {
        var x = Int.MAX_VALUE
        x += 1
        var p = 100000
        p *= 100000
        var i = Int.MAX_VALUE
        i++
        var j = Int.MIN_VALUE
        --j
        val slots = intArrayOf(Int.MAX_VALUE, 3)
        var reads = 0
        fun pick(): IntArray {
            reads += 1
            return slots
        }
        pick()[0] += 2
        CppExecutionHarness.assertProbe(
            """
            var reads = 0
            val slots = intArrayOf(Int.MAX_VALUE, 3)

            fun pick(): IntArray {
                reads += 1
                return slots
            }

            fun probe(): String {
                var x = Int.MAX_VALUE
                x += 1
                var p = 100000
                p *= 100000
                var i = Int.MAX_VALUE
                i++
                var j = Int.MIN_VALUE
                --j
                pick()[0] += 2
                return "${'$'}x|${'$'}p|${'$'}i|${'$'}j|${'$'}{slots[0]}|${'$'}reads"
            }
            """,
            "$x|$p|$i|$j|${slots[0]}|$reads",
        )
    }

    @Test
    fun `a wrapped sum inside a comparison and a step used as a value keep their meaning`() {
        val x = 5
        val y = 3
        var c = Int.MAX_VALUE
        val old = c++
        var d = Int.MAX_VALUE
        val new = ++d
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val x = 5
                val y = 3
                var c = Int.MAX_VALUE
                val old = c++
                var d = Int.MAX_VALUE
                val new = ++d
                return "${'$'}{x + 1 > y}|${'$'}{x - 9 > y}|${'$'}{if (x + y > 7) "big" else "small"}|${'$'}old|${'$'}c|${'$'}new|${'$'}d"
            }
            """,
            "${x + 1 > y}|${x - 9 > y}|${if (x + y > 7) "big" else "small"}|$old|$c|$new|$d",
        )
    }

    @Test
    fun `a step used as a value stands wherever a value does`() {
        var c = Int.MAX_VALUE
        val old = c++
        var d = Int.MAX_VALUE
        val new = ++d
        var i = 0
        val xs = intArrayOf(10, 20, 30)
        val at = xs[i++]
        val s = "S" + i++
        val picked = listOf(1, 2, 3).map { i++ }
        listOf(1, 2).forEach { i++ }
        val branch = if (i > 0) i++ else -1
        val chosen = when (i) { 8 -> i++ else -> -1 }
        run { i++ }
        val t = Tally(Int.MAX_VALUE)
        val bumped = t.bump()
        val returned = t.back()
        var f = 16777216f
        val fo = f++
        var g = 16777216f
        val gn = ++g
        var l = 9007199254740000L
        val lo = l++
        var e = Int.MIN_VALUE
        val eo = e--
        CppExecutionHarness.assertProbe(
            """
                class Tally(var n: Int) {
                fun bump(): Int = n++

                fun back(): Int {
                    return n--
                }
            }

            fun probe(): String {
                var c = Int.MAX_VALUE
                val old = c++
                var d = Int.MAX_VALUE
                val new = ++d
                var i = 0
                val xs = intArrayOf(10, 20, 30)
                val at = xs[i++]
                val s = "S" + i++
                val picked = listOf(1, 2, 3).map { i++ }
                listOf(1, 2).forEach { i++ }
                val branch = if (i > 0) i++ else -1
                val chosen =
                    when (i) {
                        8 -> i++
                        else -> -1
                    }
                run { i++ }
                val t = Tally(Int.MAX_VALUE)
                val bumped = t.bump()
                val returned = t.back()
                var f = 16777216f
                val fo = f++
                var g = 16777216f
                val gn = ++g
                var l = 9007199254740000L
                val lo = l++
                var e = Int.MIN_VALUE
                val eo = e--
                return "${'$'}old|${'$'}c|${'$'}new|${'$'}d|${'$'}at|${'$'}s|${'$'}picked|${'$'}branch|${'$'}chosen|${'$'}i|${'$'}bumped|${'$'}{t.n}|${'$'}returned|${'$'}fo|${'$'}f|${'$'}gn|${'$'}g|${'$'}lo|${'$'}l|${'$'}eo|${'$'}e"
            }
            """,
            "$old|$c|$new|$d|$at|$s|$picked|$branch|$chosen|$i|$bumped|${t.n}|$returned|$fo|$f|$gn|$g|$lo|$l|$eo|$e",
        )
    }

    @Test
    fun `a property with accessors wraps and rounds through its compound assignment and step`() {
        val h = makeHolder()
        h.hp = Int.MAX_VALUE
        h.hp += 1
        val afterPlus = h.hp
        h.hp = Int.MAX_VALUE
        h.hp++
        val afterStep = h.hp
        h.hp = Int.MAX_VALUE
        val old = h.hp++
        val new = ++h.hp
        h.hp = 100000
        h.hp *= 100000
        val product = h.hp
        val w = Wrap(makeHolder())
        w.h.hp = Int.MAX_VALUE
        val chained = w.h.hp++
        val chainedNow = w.h.hp
        h.speed = 0.1f
        h.speed += 0.2f
        val sum = h.speed
        h.speed = 16777216f
        h.speed++
        val stepped = h.speed
        CppExecutionHarness.assertProbe(
            """
                import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.externalSource

            @NativeName("Holder")
            interface Holder {
                @get:NativeName("GetHp")
                @set:NativeName("SetHp")
                var hp: Int

                @get:NativeName("GetSpeed")
                @set:NativeName("SetSpeed")
                var speed: Float
            }

            @NativeName("makeHolder")
            fun makeHolder(): Holder = externalSource()

            class Wrap(val h: Holder)

            fun probe(): String {
                val h = makeHolder()
                h.hp = Int.MAX_VALUE
                h.hp += 1
                val afterPlus = h.hp
                h.hp = Int.MAX_VALUE
                h.hp++
                val afterStep = h.hp
                h.hp = Int.MAX_VALUE
                val old = h.hp++
                val new = ++h.hp
                h.hp = 100000
                h.hp *= 100000
                val product = h.hp
                val w = Wrap(makeHolder())
                w.h.hp = Int.MAX_VALUE
                val chained = w.h.hp++
                val chainedNow = w.h.hp
                h.speed = 0.1f
                h.speed += 0.2f
                val sum = h.speed
                h.speed = 16777216f
                h.speed++
                val stepped = h.speed
                return "${'$'}afterPlus|${'$'}afterStep|${'$'}old|${'$'}new|${'$'}product|${'$'}chained|${'$'}chainedNow|${'$'}sum|${'$'}stepped"
            }
            """,
            "$afterPlus|$afterStep|$old|$new|$product|$chained|$chainedNow|$sum|$stepped",
            prelude = engine,
        )
    }

    private class Tally(var n: Int) {
        fun bump(): Int = n++

        fun back(): Int {
            return n--
        }
    }

    private class Holder {
        var hp: Int = 0
        var speed: Float = 0f
    }

    private fun makeHolder(): Holder = Holder()

    private class Wrap(val h: Holder)

    /** What the engine provides: a handle whose accessors are its own methods, as its own header would declare. */
    private val engine =
        """
        #include <cstdint>
        #include <memory>
        struct HolderState {
            int32_t hp = 0;
            float speed = 0;
        };
        // A handle: copied freely, one state behind every copy, as an engine's handles are.
        struct Holder {
            std::shared_ptr<HolderState> state = std::make_shared<HolderState>();
            int32_t GetHp() const { return state->hp; }
            void SetHp(int32_t v) const { state->hp = v; }
            float GetSpeed() const { return state->speed; }
            void SetSpeed(float v) const { state->speed = v; }
        };
        Holder makeHolder() { return Holder(); }
        """
}
