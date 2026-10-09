package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Pins the transpile → compile → run round trip itself, and with it that ktox-lib.hpp COMPILES
 * under the discovered toolchain — every probe's main.cpp pulls the whole runtime header in, so
 * a single green probe converts "reviewed by hand, never compiled" (KTOX-ISSUES #118) into an
 * executed fact.
 */
@RunWith(CppProbeBatch::class)
class CppExecutionHarnessTest {
    @Test
    fun `hello-world probe round-trips through the toolchain`() {
        CppExecutionHarness.assertProbe(
            """
                fun probe(): String = "hello"
            """,
            "hello",
        )
    }

    @Test
    fun `the issue-118 collection helpers execute correctly`() {
        // ktox::plus / ktox::minus overload on container-vs-element: `+` splices a list and
        // appends an element; `-` removes EVERY occurrence of a list RHS's elements but only
        // the FIRST occurrence of an element RHS.
        CppExecutionHarness.assertProbe(
            """
                fun probe(): String {
                    val base = listOf(1, 2, 2, 3)
                    val spliced = base + listOf(4, 5)
                    val appended = base + 9
                    val minusAll = base - listOf(2)
                    val minusFirst = base - 2
                    return "${'$'}{spliced.size}/${'$'}{appended.size}/${'$'}{minusAll.size}/${'$'}{minusFirst.size}"
                }
            """,
            "6/5/2/3",
        )
    }
}
