package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Arguments are evaluated LEFT TO RIGHT, as Kotlin evaluates them, EXECUTED under zig c++.
 *
 * Kotlin guarantees the order; C++ leaves it unspecified, so a call whose arguments have side effects can answer
 * differently there. It happens to match under the toolchain ktox provisions, which is worth PINNING rather than
 * assuming - and the case that is really at risk is a NAMED argument list, because ktox reorders those itself to
 * reach the declared slots. Reordering the slots must not reorder the evaluation.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppArgumentOrderTest {
    private var trace = ""

    private fun step(name: String): Int {
        trace += name
        return name.length
    }

    private fun taking(
        a: Int,
        b: Int,
        c: Int,
    ): String = "$a$b$c"

    private fun positional(): String {
        trace = ""
        val answer = taking(step("a"), step("bb"), step("ccc"))
        return "$trace/$answer"
    }

    private fun named(): String {
        trace = ""
        val answer = taking(c = step("a"), a = step("bb"), b = step("ccc"))
        return "$trace/$answer"
    }

    @Test
    fun `positional arguments evaluate left to right`() {
        CppExecutionHarness.assertProbe(
            """
            var trace = ""

            fun step(name: String): Int {
                trace += name
                return name.length
            }

            fun taking(a: Int, b: Int, c: Int): String = "${'$'}a${'$'}b${'$'}c"

            fun probe(): String {
                val answer = taking(step("a"), step("bb"), step("ccc"))
                return "${'$'}trace/${'$'}answer"
            }
            """,
            positional(),
        )
    }

    @Test
    fun `named arguments evaluate where they are WRITTEN, not where they land`() {
        CppExecutionHarness.assertProbe(
            """
            var trace = ""

            fun step(name: String): Int {
                trace += name
                return name.length
            }

            fun taking(a: Int, b: Int, c: Int): String = "${'$'}a${'$'}b${'$'}c"

            fun probe(): String {
                val answer = taking(c = step("a"), a = step("bb"), b = step("ccc"))
                return "${'$'}trace/${'$'}answer"
            }
            """,
            named(),
        )
    }
}
