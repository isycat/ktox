package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A jump-elvis where it only SOMETIMES runs, or where its value is the value of its block, EXECUTED under zig c++.
 *
 * The lowering is core's, so this backend shared lua's defects: an if-branch or brace-less loop body lifted
 * `f(x) ?: return` above the whole statement, and a lambda whose last statement is a jump-elvis lost its value. See
 * the lua twin, LuaJumpElvisBranchTest, for the shapes in full.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
@RunWith(CppProbeBatch::class)
class CppJumpElvisBranchTest {
    private val prelude =
        """
        var calls = 0

        fun f(x: Int?): Int? {
            calls++
            return x
        }

        fun half(n: Int): Int? = if (n % 2 == 0) n / 2 else null
        """.trimIndent()

    private fun probe(source: String): String = prelude + "\n\n" + source.trimIndent() + "\n"

    // The same functions, answered by this JVM's Kotlin.
    private var calls = 0

    private fun f(x: Int?): Int? {
        calls++
        return x
    }

    private fun half(n: Int): Int? = if (n % 2 == 0) n / 2 else null

    private fun ifBranch(
        c: Boolean,
        x: Int?,
    ): String {
        calls = 0
        val h = if (c) f(x) ?: return "ret/$calls" else 7
        return "$h/$calls"
    }

    private fun whenEntry(
        k: Int,
        x: Int?,
    ): String {
        calls = 0
        val h =
            when (k) {
                1 -> f(x) ?: return "ret/$calls"
                else -> 7
            }
        return "$h/$calls"
    }

    private fun statementIf(
        c: Boolean,
        x: Int?,
    ): String {
        calls = 0
        if (c) f(x) ?: return "ret/$calls" else calls += 10
        return "done/$calls"
    }

    @Test
    fun `an if-branch jump-elvis runs only on its own branch`() {
        CppExecutionHarness.assertProbe(
            probe(
                """
                fun ifBranch(c: Boolean, x: Int?): String {
                    calls = 0
                    val h = if (c) f(x) ?: return "ret/" + calls else 7
                    return "" + h + "/" + calls
                }

                fun probe(): String =
                    ifBranch(true, 5) + "|" + ifBranch(true, null) + "|" + ifBranch(false, 5) + "|" + ifBranch(false, null)
                """,
            ),
            ifBranch(true, 5) + "|" + ifBranch(true, null) + "|" + ifBranch(false, 5) + "|" + ifBranch(false, null),
        )
    }

    @Test
    fun `a when-entry jump-elvis runs only on its own entry`() {
        CppExecutionHarness.assertProbe(
            probe(
                """
                fun whenEntry(k: Int, x: Int?): String {
                    calls = 0
                    val h = when (k) {
                        1 -> f(x) ?: return "ret/" + calls
                        else -> 7
                    }
                    return "" + h + "/" + calls
                }

                fun probe(): String =
                    whenEntry(1, 5) + "|" + whenEntry(1, null) + "|" + whenEntry(2, 5) + "|" + whenEntry(2, null)
                """,
            ),
            whenEntry(1, 5) + "|" + whenEntry(1, null) + "|" + whenEntry(2, 5) + "|" + whenEntry(2, null),
        )
    }

    @Test
    fun `a statement if keeps its jump-elvis on its own branch`() {
        CppExecutionHarness.assertProbe(
            probe(
                """
                fun statementIf(c: Boolean, x: Int?): String {
                    calls = 0
                    if (c) f(x) ?: return "ret/" + calls else calls += 10
                    return "done/" + calls
                }

                fun probe(): String = statementIf(true, 5) + "|" + statementIf(true, null) + "|" + statementIf(false, 5)
                """,
            ),
            statementIf(true, 5) + "|" + statementIf(true, null) + "|" + statementIf(false, 5),
        )
    }

    @Test
    fun `a loop body without braces keeps its jump-elvis inside the loop`() {
        var total = 0
        for (x in listOf(1, 2, 3, 4)) total += half(x) ?: continue
        CppExecutionHarness.assertProbe(
            probe(
                """
                fun probe(): String {
                    var total = 0
                    for (x in listOf(1, 2, 3, 4)) total += half(x) ?: continue
                    return "" + total
                }
                """,
            ),
            "" + total,
        )
    }

    @Test
    fun `a lambda's last-statement jump-elvis keeps its value`() {
        CppExecutionHarness.assertProbe(
            probe(
                """
                fun probe(): String =
                    listOf(1, 2, 3).map { half(it) ?: return@map 0 }.joinToString(",") + "|" +
                        listOf(2, 4).map { half(it) ?: throw IllegalStateException() }.joinToString(",")
                """,
            ),
            listOf(1, 2, 3).map { half(it) ?: return@map 0 }.joinToString(",") + "|" +
                listOf(2, 4).map { half(it) ?: throw IllegalStateException() }.joinToString(","),
        )
    }

    private fun safeArg(
        a: Int?,
        x: Int?,
    ): String {
        val h = a?.plus(f(x) ?: return "ret")
        return "" + h
    }

    private fun safeArgExpected(): String {
        calls = 0
        val first = safeArg(null, 5) + "/" + calls
        val second = safeArg(2, null) + "/" + calls
        val third = safeArg(2, 3) + "/" + calls
        return first + "|" + second + "|" + third
    }

    @Test
    fun `a jump-elvis in a safe call's argument runs only when the receiver is not null`() {
        CppExecutionHarness.assertProbe(
            probe(
                """
                fun safeArg(a: Int?, x: Int?): String {
                    val h = a?.plus(f(x) ?: return "ret")
                    return "" + h
                }

                fun probe(): String {
                    calls = 0
                    val first = safeArg(null, 5) + "/" + calls
                    val second = safeArg(2, null) + "/" + calls
                    val third = safeArg(2, 3) + "/" + calls
                    return first + "|" + second + "|" + third
                }
                """,
            ),
            safeArgExpected(),
        )
    }
}
