package com.isycat.ktox.cpp

import kotlin.test.Test

/**
 * The functions of the Kotlin-written runtime core declares into each file that calls them (KtoxKotlinRuntime), in a
 * program of more than one file of a package, EXECUTED under zig c++. Each file of a package declares the ones it calls,
 * and a package's files are one namespace in C++, included into one translation unit: two files calling `split` both
 * defined it and gave its defaults twice, and the file-private helpers core renamed apart for each file had no prototype
 * before the function that calls them. Each expected value is what the same Kotlin answers in this JVM.
 */
class CppKotlinRuntimeAcrossFilesTest {
    @Test
    fun `two files of one package that call the Kotlin-written runtime are one program`() {
        CppExecutionHarness.assertProgram(
            mapOf(
                "First.kt" to
                    """
                    package demo

                    fun first(): String = "a,b;c".split(",", ";").joinToString("|") + "abc".indexOf("c")
                    """,
                "Second.kt" to
                    """
                    package demo

                    fun second(): String = "x-y".split("-").joinToString("|") + "xyz".indexOf("z")
                    """,
            ),
            printed = "demo::first() + \" \" + demo::second()",
            expected = "a|b|c2 x|y2",
        )
    }
}
