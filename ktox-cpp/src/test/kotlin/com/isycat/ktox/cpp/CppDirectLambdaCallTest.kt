package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A lambda called where it is written, EXECUTED under zig c++: `{ x: Int -> x + 1 }(3)`, `({ x: Int -> x * 2 })(4)`
 * and `(C::f)(C(), 3)` were written as their Kotlin TEXT (a callee that is not a name was never rendered), which did
 * not compile. Core parenthesizes the bare form; C++ renders the callee expression and calls it. Every expected value
 * is what the same Kotlin answers here.
 */
@RunWith(CppProbeBatch::class)
class CppDirectLambdaCallTest {
    private class C(val base: Int = 10) {
        fun f(n: Int): Int = base + n
    }

    private fun expected(): String {
        val direct = { x: Int -> x + 1 }(3)
        val wrapped = ({ x: Int -> x * 2 })(4)
        val unbound = (C::f)(C(), 3)
        val invoked = C::f.invoke(C(20), 4)
        val c = C(30)
        val bound = (c::f)(5)
        val held: (C, Int) -> Int = C::f
        val viaHeld = held(C(40), 6)
        return "$direct|$wrapped|$unbound|$invoked|$bound|$viaHeld"
    }

    @Test
    fun `a lambda and a reference called where they are written`() {
        CppExecutionHarness.assertProbe(
            """
            class C(val base: Int = 10) {
                fun f(n: Int): Int = base + n
            }

            fun probe(): String {
                val direct = { x: Int -> x + 1 }(3)
                val wrapped = ({ x: Int -> x * 2 })(4)
                val unbound = (C::f)(C(), 3)
                val invoked = C::f.invoke(C(20), 4)
                val c = C(30)
                val bound = (c::f)(5)
                val held: (C, Int) -> Int = C::f
                val viaHeld = held(C(40), 6)
                return "${'$'}{direct}|${'$'}{wrapped}|${'$'}{unbound}|${'$'}{invoked}|${'$'}{bound}|${'$'}{viaHeld}"
            }
            """,
            expected(),
        )
    }
}
