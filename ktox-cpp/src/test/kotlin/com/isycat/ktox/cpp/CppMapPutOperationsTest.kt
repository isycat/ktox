package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's `getOrPut`, `putIfAbsent` and `getValue` on a MutableMap, EXECUTED under zig c++. Core stamps all three
 * (they are in MAP_FUNCTIONS, and a Map receiver is a STDLIB_DISPATCH_TYPE), but the C++ emitter had no branch for
 * any of them, so each went out as a verbatim member call on a `ktox::LinkedMap` that has no such member — valid
 * Kotlin the backend could not build. Each expected value is what the same Kotlin answers in this JVM.
 *
 * `getValue` is covered here only for a key the map HOLDS. Kotlin throws NoSuchElementException for one it does not,
 * and that type maps to nothing in C++ today, so the throwing face is pinned with the fix that maps it.
 */
@RunWith(CppProbeBatch::class)
class CppMapPutOperationsTest {
    @Test
    fun `getOrPut inserts once and answers the value under the key`() {
        val m = mutableMapOf("a" to 1)
        val fresh = m.getOrPut("b") { 9 }
        val existing = m.getOrPut("a") { 99 }
        var order = ""
        for ((k, v) in m) order = order + k + "=" + v + ","
        val kotlin = "" + fresh + "|" + existing + "|" + m.size + "|" + order
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val m = mutableMapOf("a" to 1)
                val fresh = m.getOrPut("b") { 9 }
                val existing = m.getOrPut("a") { 99 }
                var order = ""
                for ((k, v) in m) order = order + k + "=" + v + ","
                return "" + fresh + "|" + existing + "|" + m.size + "|" + order
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `putIfAbsent answers the previous value, and null when it wrote`() {
        val m = mutableMapOf("a" to 1)
        val wrote = m.putIfAbsent("b", 2)
        val kept = m.putIfAbsent("a", 77)
        val kotlin = "" + wrote + "|" + kept + "|" + m["a"] + "|" + m["b"] + "|" + m.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val m = mutableMapOf("a" to 1)
                val wrote = m.putIfAbsent("b", 2)
                val kept = m.putIfAbsent("a", 77)
                return "" + wrote + "|" + kept + "|" + m["a"] + "|" + m["b"] + "|" + m.size
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `getValue answers the value a held key carries`() {
        val m = mutableMapOf("a" to 1, "b" to 2)
        val kotlin = "" + m.getValue("a") + "|" + m.getValue("b")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val m = mutableMapOf("a" to 1, "b" to 2)
                return "" + m.getValue("a") + "|" + m.getValue("b")
            }
            """,
            kotlin,
        )
    }
}
