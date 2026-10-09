package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A constructor call that omits EVERY argument, EXECUTED under zig c++: `C()` for `class C(val base: Int = 10)` was
 * `std::make_shared<C>()` - the argument reorderer answers no placeholders for a call that passes nothing, so no
 * defaulted slot was materialized, and the emitted constructor takes its argument: a compile error, as a value, as an
 * argument, as a receiver and inside a held lambda's call alike. Every expected value is what the same Kotlin answers
 * here.
 */
@RunWith(CppProbeBatch::class)
class CppOmittedConstructorArgumentsTest {
    private class C(val base: Int = 10) {
        fun f(n: Int): Int = base + n
    }

    private class P(val x: Int = 1, val y: String = "s")

    private fun take(c: C, n: Int): Int = c.f(n)

    private fun expected(): String {
        val z = C()
        val a = take(C(), 1)
        val b = C().f(2)
        val held: (C, Int) -> Int = { c, n -> c.f(n) }
        val d = held(C(), 3)
        val p = P()
        val q = P(5)
        val r = P(y = "t")
        return "${z.base}|$a|$b|$d|${p.x}${p.y}|${q.x}${q.y}|${r.x}${r.y}"
    }

    @Test
    fun `every argument omitted, each defaulted slot materialized`() {
        CppExecutionHarness.assertProbe(
            """
            class C(val base: Int = 10) {
                fun f(n: Int): Int = base + n
            }

            class P(val x: Int = 1, val y: String = "s")

            fun take(c: C, n: Int): Int = c.f(n)

            fun probe(): String {
                val z = C()
                val a = take(C(), 1)
                val b = C().f(2)
                val held: (C, Int) -> Int = { c, n -> c.f(n) }
                val d = held(C(), 3)
                val p = P()
                val q = P(5)
                val r = P(y = "t")
                return "${'$'}{z.base}|${'$'}{a}|${'$'}{b}|${'$'}{d}|${'$'}{p.x}${'$'}{p.y}|${'$'}{q.x}${'$'}{q.y}|${'$'}{r.x}${'$'}{r.y}"
            }
            """,
            expected(),
        )
    }
}
