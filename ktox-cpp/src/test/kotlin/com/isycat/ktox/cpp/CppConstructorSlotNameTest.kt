package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A constructor `val`/`var` parameter named with a Lua reserved word, EXECUTED under zig c++.
 *
 * The lua twin (LuaConstructorSlotNameTest) is where these shapes failed: the lua emitter spells such a parameter's
 * slot itself. C++ reserves none of these names; this pins the same shapes here, with two differences that are this
 * backend's documented limitations (docs/known-limitations.md) and nothing to do with the names: `copy` is called
 * without overrides, and the parameter whose default reads another parameter is passed explicitly. The constructed
 * object is held in a local rather than handed to `let`, whose C++ helper does not take a temporary yet.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
@RunWith(CppProbeBatch::class)
class CppConstructorSlotNameTest {
    private data class D(
        val end: Int,
        val end_: Int,
    )

    private class E(
        val then: Int,
    ) {
        val s = thenUnderscore * 10 + then
    }

    private class G(
        val end: Int,
        val then: Int = end + 1,
    ) {
        val twice = end * 2
        var total = 0

        init {
            total += end + then
        }
    }

    @Test
    fun `a keyword-named constructor property is read inside the constructor`() {
        CppExecutionHarness.assertProbe(
            """
            class G(val end: Int, val then: Int = end + 1) {
                val twice = end * 2
                var total = 0

                init {
                    total += end + then
                }
            }

            fun probe(): String {
                val g = G(3, 4)
                return "" + g.twice + "," + g.total + "," + g.then
            }
            """,
            G(3, 4).let { g -> "" + g.twice + "," + g.total + "," + g.then },
        )
    }

    @Test
    fun `a parameter spelled like the respelling keeps its own value`() {
        CppExecutionHarness.assertProbe(
            """
            data class D(val end: Int, val end_: Int)

            fun probe(): String {
                val d = D(1, 2)
                return "" + d.end + "," + d.end_ + "|" + d.copy() + "|" + d
            }
            """,
            D(1, 2).let { d -> "" + d.end + "," + d.end_ + "|" + d.copy() + "|" + d },
        )
    }

    @Test
    fun `a top-level name spelled like the respelling is still read`() {
        CppExecutionHarness.assertProbe(
            """
            val then_ = 9

            class E(val then: Int) {
                val s = then_ * 10 + then
            }

            fun probe(): String = "" + E(1).s + "," + E(1).then
            """,
            "" + E(1).s + "," + E(1).then,
        )
    }
}

private const val thenUnderscore = 9
