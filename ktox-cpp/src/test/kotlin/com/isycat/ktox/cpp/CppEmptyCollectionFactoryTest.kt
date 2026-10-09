package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * An empty collection built from the type its variable is declared with, EXECUTED under zig c++. `mutableListOf()`,
 * `listOf()` and `emptyList()` with no type argument emitted `ktox::List{}`, and empty braces deduce no element type,
 * so none of the three compiled. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppEmptyCollectionFactoryTest {
    @Test
    fun `an empty list, set and map take their type from the declaration`() {
        val xs: MutableList<Int> = mutableListOf()
        xs.add(1)
        val ys: List<String> = listOf()
        val zs: List<Int> = emptyList()
        val s: MutableSet<Int> = mutableSetOf()
        s.add(2)
        val m: MutableMap<String, Int> = mutableMapOf()
        m["a"] = 3
        val kotlin = "" + xs.size + "|" + ys.size + "|" + zs.size + "|" + s.size + "|" + m.size
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs: MutableList<Int> = mutableListOf()
                xs.add(1)
                val ys: List<String> = listOf()
                val zs: List<Int> = emptyList()
                val s: MutableSet<Int> = mutableSetOf()
                s.add(2)
                val m: MutableMap<String, Int> = mutableMapOf()
                m["a"] = 3
                return "" + xs.size + "|" + ys.size + "|" + zs.size + "|" + s.size + "|" + m.size
            }
            """,
            kotlin,
        )
    }
}
