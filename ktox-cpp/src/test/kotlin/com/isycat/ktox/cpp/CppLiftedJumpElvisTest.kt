package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A jump-elvis core LIFTS out of an expression keeps the frontend's types, EXECUTED under zig c++.
 *
 * Core lifts `g(f(x) ?: return "E/" + calls)` into `val __ktox_jumpN = f(x) ?: return "E/" + calls` before the
 * statement. It built that declaration and then inserted it with `addBefore`, which inserts a COPY: the moved `f(x)`
 * and the `return` became fresh nodes the frontend never analyzed. This backend decides a string concatenation from
 * the operands' types, so `"E/" + calls` lost it and went out as `"E/" + calls` — `const char*` arithmetic, which
 * answered `/` (the literal advanced by one) where Kotlin answers `E/1`. It compiled and ran.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppLiftedJumpElvisTest {
    private var calls = 0

    private fun f(x: Int?): Int? {
        calls++
        return x
    }

    private fun g(n: Int): String = "g$n"

    private fun lifted(x: Int?): String {
        calls = 0
        return g(f(x) ?: return "E/$calls")
    }

    @Test
    fun `a lifted jump-elvis keeps the frontend's types`() {
        CppExecutionHarness.assertProbe(
            """
            var calls = 0

            fun f(x: Int?): Int? {
                calls++
                return x
            }

            fun g(n: Int): String = "g" + n

            fun lifted(x: Int?): String {
                calls = 0
                return g(f(x) ?: return "E/" + calls)
            }

            fun probe(): String = lifted(5) + "|" + lifted(null)
            """,
            lifted(5) + "|" + lifted(null),
        )
    }
}
