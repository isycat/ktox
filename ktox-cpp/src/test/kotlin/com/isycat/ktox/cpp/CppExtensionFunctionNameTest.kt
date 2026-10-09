package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * An extension function is declared under the name its call sites use, EXECUTED under zig c++. Core rewrites a call to
 * an extension on a source class into its free name (`Box_bump(b)`), and the declaration emitter adds the receiver
 * prefix; C++ added none, so `fun Box.bump()` was declared as `bump` and every call to it named an undeclared function.
 */
@RunWith(CppProbeBatch::class)
class CppExtensionFunctionNameTest {
    @Test
    fun `extensions on a class, their overloads, an implicit-receiver call and a primitive receiver resolve`() {
        CppExecutionHarness.assertProbe(
            """
            class Box(var n: Int)
            fun Box.bump() { n = n + 1 }
            fun Box.add(k: Int) { n = n + k }
            fun Box.add(s: String) { n = n + s.length }
            fun Box.bumpTwice() {
                bump()
                bump()
            }
            fun Int.twice(): Int = this * 2
            fun probe(): String {
                val b = Box(0)
                b.bump()
                b.add(10)
                b.add("abc")
                b.bumpTwice()
                return "" + b.n + "," + 21.twice()
            }
            """,
            "16,42",
        )
    }
}
