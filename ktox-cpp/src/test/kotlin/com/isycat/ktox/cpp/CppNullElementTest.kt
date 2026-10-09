package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A collection HOLDS a null, EXECUTED under zig c++.
 *
 * The twin of LuaNullElementTest, which is where the bug was: a lua table cannot hold a nil, so every Kotlin
 * collection with a nullable element type silently lost its nulls. A C++ container holds a real empty handle, so
 * these shapes are expected to have been right all along - which is exactly why they are run here, since "the other
 * targets already do this" is a claim and not a fact until something executes it.
 *
 * `listOfNotNull`, a lambda whose whole body is a comparison (`count { it == null }`) and an `if` EXPRESSION whose
 * branches are a String and a `String?` (`if (x == null) "-" else x`) are NOT here: C++ does not compile any of the
 * three, loudly, and each is its own gap rather than anything about holding a null. LuaNullElementTest covers them.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppNullElementTest {
    @Test
    fun `a list literal keeps its null elements`() {
        val xs = listOf("a", null, "b")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf("a", null, "b")
                return "${'$'}{xs.size}|${'$'}{xs.joinToString()}|${'$'}{xs[1]}"
            }
            """,
            "${xs.size}|${xs.joinToString()}|${xs[1]}",
        )
    }

    @Test
    fun `a list of nothing but nulls has its length`() {
        val xs = listOf<String?>(null, null, null)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf<String?>(null, null, null)
                return "${'$'}{xs.size}|${'$'}{xs.isEmpty()}"
            }
            """,
            "${xs.size}|${xs.isEmpty()}",
        )
    }

    @Test
    fun `a mutable list stores a null where it was put`() {
        val xs = mutableListOf<String?>()
        xs.add(null)
        xs.add("z")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = mutableListOf<String?>()
                xs.add(null)
                xs.add("z")
                return "${'$'}{xs.size}|${'$'}{xs.joinToString()}|${'$'}{xs[0]}"
            }
            """,
            "${xs.size}|${xs.joinToString()}|${xs[0]}",
        )
    }

    @Test
    fun `a map holds an entry whose value is null`() {
        val m = mapOf<String, String?>("k" to null, "j" to "v")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val m = mapOf<String, String?>("k" to null, "j" to "v")
                return "${'$'}{m.size}|${'$'}{m.containsKey("k")}|${'$'}{m["k"]}|${'$'}{m["j"]}"
            }
            """,
            "${m.size}|${m.containsKey("k")}|${m["k"]}|${m["j"]}",
        )
    }

    @Test
    fun `a lambda sees the null the collection holds`() {
        val xs = listOf("a", null, "bb")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf("a", null, "bb")
                return "${'$'}{xs.filterNotNull().joinToString()}|${'$'}{xs.filterNotNull().size}"
            }
            """,
            "${xs.filterNotNull().joinToString()}|${xs.filterNotNull().size}",
        )
    }

    @Test
    fun `a for loop reads the null element`() {
        val xs = listOf("a", null, "b")
        var nulls = 0
        for (x in xs) {
            if (x == null) nulls += 1
        }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = listOf("a", null, "b")
                var nulls = 0
                for (x in xs) {
                    if (x == null) nulls += 1
                }
                return "${'$'}nulls"
            }
            """,
            "$nulls",
        )
    }
}
