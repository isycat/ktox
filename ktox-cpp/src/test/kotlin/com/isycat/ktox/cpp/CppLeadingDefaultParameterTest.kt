package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A defaulted parameter BEFORE one without a default — Kotlin's usual shape for a trailing lambda —
 * EXECUTED. The signature carried the default where C++ allows none (MSVC C2548: "missing default
 * argument"), so no such function compiled; each call site fills the slot instead.
 */
@RunWith(CppProbeBatch::class)
class CppLeadingDefaultParameterTest {
    @Test
    fun `a default before a parameter without one is filled at the call site`() {
        CppExecutionHarness.assertProbe(
            """
                fun label(prefix: String = "#", n: Int): String = "${'$'}prefix${'$'}n"

                fun calls(extra: String = "none", block: () -> Int): String = "${'$'}extra:${'$'}{block()}"

                fun probe(): String {
                    val named = label(n = 3)
                    val positional = label("@", 4)
                    val lambdaOnly = calls { 1 }
                    val both = calls("x") { 2 }
                    return "${'$'}named|${'$'}positional|${'$'}lambdaOnly|${'$'}both"
                }
            """,
            "#3|@4|none:1|x:2",
        )
    }
}
