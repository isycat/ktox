package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * The collection operations JS used to REFUSE, EXECUTED under zig c++.
 *
 * The third face of JsRefusedCollectionOpsTest: JS had no lowering for `elementAt`, `single`, `partition`, `zip` or
 * `flatten` and refused them at transpile time. Whatever C++ answers for the same Kotlin has to be the same, so it
 * is executed rather than assumed.
 *
 * `elementAt`, `single` and `partition` are NOT here: ktox::List has no such member and C++ does not compile any of
 * the three. That is C++'s own version of the same gap, loud, and its own fix.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppRefusedCollectionOpsTest {
    @Test
    fun `flatten joins one level`() {
        val xss = listOf(listOf(1, 2), listOf(3))
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xss = listOf(listOf(1, 2), listOf(3))
                return "${'$'}{xss.flatten().size}|${'$'}{xss.flatten().joinToString()}"
            }
            """,
            "${xss.flatten().size}|${xss.flatten().joinToString()}",
        )
    }

    @Test
    fun `zip pairs up to the shorter of the two`() {
        val names = listOf("a", "b", "c")
        val counts = listOf(1, 2)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val names = listOf("a", "b", "c")
                val counts = listOf(1, 2)
                return "${'$'}{names.zip(counts).size}"
            }
            """,
            "${names.zip(counts).size}",
        )
    }
}
