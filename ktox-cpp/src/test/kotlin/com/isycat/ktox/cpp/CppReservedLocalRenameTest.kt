package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Locals and parameters core renames because a target reserves their name, EXECUTED under zig c++.
 *
 * The rename is core's and the lowered tree is shared, so it reaches this backend too. The lua twin
 * (LuaReservedLocalRenameTest) has the account of each shape.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
@RunWith(CppProbeBatch::class)
class CppReservedLocalRenameTest {
    private fun f(
        end: Int,
        then: Int = 2,
    ): Int = end * 10 + then

    private fun shadowed(): Int {
        val end_ = 1
        var r = 0
        run {
            val end = 2
            r = end_ * 10 + end
        }
        return r
    }

    private fun lambdaShadowed(): Int {
        val then_ = 5
        val g = { then: Int -> then_ * 10 + then }
        return g(7)
    }

    @Test
    fun `a named argument reaches a renamed parameter`() {
        CppExecutionHarness.assertProbe(
            """
            fun f(end: Int, then: Int = 2): Int = end * 10 + then

            fun probe(): String = "" + f(then = 3, end = 1) + "," + f(end = 4)
            """,
            "" + f(then = 3, end = 1) + "," + f(end = 4),
        )
    }

    private fun h(end: Int?): String = "x" + end

    @Test
    fun `a renamed nullable parameter keeps its type`() {
        CppExecutionHarness.assertProbe(
            """
            fun h(end: Int?): String = "x" + end

            fun probe(): String = h(null) + "," + h(3)
            """,
            h(null) + "," + h(3),
        )
    }

    @Test
    fun `a renamed local does not take the name of one the file already has`() {
        CppExecutionHarness.assertProbe(
            """
            fun shadowed(): Int {
                val end_ = 1
                var r = 0
                run {
                    val end = 2
                    r = end_ * 10 + end
                }
                return r
            }

            fun probe(): String = "" + shadowed()
            """,
            "" + shadowed(),
        )
    }

    @Test
    fun `a renamed lambda parameter does not take the name of one the file already has`() {
        CppExecutionHarness.assertProbe(
            """
            fun lambdaShadowed(): Int {
                val then_ = 5
                val g = { then: Int -> then_ * 10 + then }
                return g(7)
            }

            fun probe(): String = "" + lambdaShadowed()
            """,
            "" + lambdaShadowed(),
        )
    }
}
