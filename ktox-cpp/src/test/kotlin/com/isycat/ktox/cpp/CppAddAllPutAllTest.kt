package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * addAll and putAll read their argument once, and putAll replaces the value of a key the map already holds, EXECUTED
 * under zig c++. Both emitted `insert(args.begin(), args.end())`, which spells the argument TWICE: a temporary built
 * one container per spelling, so the range ran between two different containers. putAll also kept the value an
 * existing key had, where Kotlin replaces it. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppAddAllPutAllTest {
    @Test
    fun `addAll appends every element of a temporary and of a named list`() {
        val xs = mutableListOf(1)
        xs.addAll(listOf(2, 3))
        val more = listOf(4, 5)
        xs.addAll(more)
        val kotlin = "" + xs.size + "|" + xs.joinToString(",")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = mutableListOf(1)
                xs.addAll(listOf(2, 3))
                val more = listOf(4, 5)
                xs.addAll(more)
                return "" + xs.size + "|" + xs.joinToString(",")
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `putAll replaces the value of a key the map already holds`() {
        val m = mutableMapOf<String, Int>()
        m["a"] = 1
        m["b"] = 2
        m.putAll(mapOf<String, Int>("a" to 9, "c" to 3))
        var order = ""
        for ((k, v) in m) order = order + k + "=" + v + ","
        val kotlin = "" + m.size + "|" + m["a"] + "|" + m["c"] + "|" + order
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val m = mutableMapOf<String, Int>()
                m["a"] = 1
                m["b"] = 2
                m.putAll(mapOf<String, Int>("a" to 9, "c" to 3))
                var order = ""
                for ((k, v) in m) order = order + k + "=" + v + ","
                return "" + m.size + "|" + m["a"] + "|" + m["c"] + "|" + order
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a set addAll still answers whether anything was new`() {
        val s = mutableSetOf(1)
        val addedNew = s.addAll(listOf(1, 2))
        val addedNothing = s.addAll(listOf(1, 2))
        val kotlin = "" + s.size + "|" + addedNew + "|" + addedNothing
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val s = mutableSetOf(1)
                val addedNew = s.addAll(listOf(1, 2))
                val addedNothing = s.addAll(listOf(1, 2))
                return "" + s.size + "|" + addedNew + "|" + addedNothing
            }
            """,
            kotlin,
        )
    }
}
