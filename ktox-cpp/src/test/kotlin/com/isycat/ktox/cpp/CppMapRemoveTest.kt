package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `remove(key)` on a map deletes by KEY and answers what the key held, EXECUTED under zig c++. The call emitted the
 * LIST shape — erase over the elements equal to the argument — which over a map of pairs did not compile at all.
 * Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppMapRemoveTest {
    @Test
    fun `remove takes a key out of the map and answers what it held`() {
        val ages = mutableMapOf<String, Int>()
        ages["ada"] = 36
        ages["alan"] = 41
        ages["grace"] = 45
        val removed = ages.remove("alan")
        val missing = ages.remove("nobody")
        var order = ""
        for ((k, v) in ages) order = order + k + "=" + v + ","
        val kotlin = "" + removed + "|" + missing + "|" + ages.size + "|" + ages.containsKey("alan") + "|" + order
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val ages = mutableMapOf<String, Int>()
                ages["ada"] = 36
                ages["alan"] = 41
                ages["grace"] = 45
                val removed = ages.remove("alan")
                val missing = ages.remove("nobody")
                var order = ""
                for ((k, v) in ages) order = order + k + "=" + v + ","
                return "" + removed + "|" + missing + "|" + ages.size + "|" + ages.containsKey("alan") + "|" + order
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `remove on a list still takes out the element`() {
        val xs = mutableListOf(1, 2, 3, 2)
        val took = xs.remove(2)
        val nothing = xs.remove(9)
        val kotlin = "" + took + "|" + nothing + "|" + xs.size + "|" + xs.joinToString(",")
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val xs = mutableListOf(1, 2, 3, 2)
                val took = xs.remove(2)
                val nothing = xs.remove(9)
                return "" + took + "|" + nothing + "|" + xs.size + "|" + xs.joinToString(",")
            }
            """,
            kotlin,
        )
    }
}
