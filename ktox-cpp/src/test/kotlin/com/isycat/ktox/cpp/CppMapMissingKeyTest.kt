package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Reading a key a map does not hold answers null and leaves the map alone, EXECUTED under zig c++. The read emitted
 * C++'s `operator[]`, which PUTS a default value under a missing key and answers it, so the read grew the map and
 * answered 0 where Kotlin answers null. The write faces still put. Each expected value is what the same Kotlin
 * answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppMapMissingKeyTest {
    @Test
    fun `reading a key the map does not hold answers null and does not put it`() {
        val ages = mutableMapOf<String, Int>()
        ages["ada"] = 36
        val missing = ages["alan"]
        val present = ages["ada"]
        val sizeAfterRead = ages.size
        val kotlin = "" + missing + "|" + present + "|" + sizeAfterRead + "|" + (missing == null)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val ages = mutableMapOf<String, Int>()
                ages["ada"] = 36
                val missing = ages["alan"]
                val present = ages["ada"]
                val sizeAfterRead = ages.size
                return "" + missing + "|" + present + "|" + sizeAfterRead + "|" + (missing == null)
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `elvis, not-null and safe call read through a map`() {
        val ages = mutableMapOf<String, Int>()
        ages["ada"] = 36
        val fallback = ages["alan"] ?: 0
        val sure = ages["ada"]!!
        val doubled = ages["ada"]?.let { it * 2 }
        val none = ages["alan"]?.let { it * 2 }
        val kotlin = "" + fallback + "|" + sure + "|" + doubled + "|" + none
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val ages = mutableMapOf<String, Int>()
                ages["ada"] = 36
                val fallback = ages["alan"] ?: 0
                val sure = ages["ada"]!!
                val doubled = ages["ada"]?.let { it * 2 }
                val none = ages["alan"]?.let { it * 2 }
                return "" + fallback + "|" + sure + "|" + doubled + "|" + none
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `writing through a map still puts`() {
        val ages = mutableMapOf<String, Int>()
        ages["ada"] = 36
        ages["ada"] = ages["ada"]!! + 1
        ages["alan"] = 41
        val kotlin = "" + ages.size + "|" + ages["ada"] + "|" + ages["alan"]
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val ages = mutableMapOf<String, Int>()
                ages["ada"] = 36
                ages["ada"] = ages["ada"]!! + 1
                ages["alan"] = 41
                return "" + ages.size + "|" + ages["ada"] + "|" + ages["alan"]
            }
            """,
            kotlin,
        )
    }
}
