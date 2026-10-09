package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A `List<Boolean>` holds Boolean VALUES, EXECUTED under zig c++.
 *
 * ktox::List kept its elements in a std::vector, and std::vector<bool> is the one specialization that does not hold
 * its element type: it packs the elements into bits and answers a PROXY object for each. So reading an element did
 * not copy a value. `val first = flags[0]` became `const auto first = flags[0]`, a live view of the slot, and it
 * changed when the slot was written; `toString(flags[0])` found no Boolean overload for the proxy and printed `1`.
 * Output that compiled, ran, and answered wrong.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppBooleanListTest {
    @Test
    fun `a Boolean read from a list is a value, not a live view of its slot`() {
        val flags = mutableListOf(true, false)
        val first = flags[0]
        flags[0] = false
        val kotlin = "" + (first == true) + "/" + (flags[0] == false)
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val flags = mutableListOf(true, false)
                val first = flags[0]
                flags[0] = false
                return "" + (first == true) + "/" + (flags[0] == false)
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a Boolean element prints as Kotlin prints it`() {
        val flags = mutableListOf(true, false)
        val kotlin = "" + flags[0] + "," + flags[1]
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val flags = mutableListOf(true, false)
                return "" + flags[0] + "," + flags[1]
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a Boolean list loops, writes and sorts over real values`() {
        val flags = mutableListOf(true, false, true)
        var n = 0
        for (f in flags) if (f) n++
        flags[1] = !flags[1]
        val sorted = listOf(true, false, true).sorted()
        val kotlin = "" + n + "," + flags[1] + "," + sorted[0] + "," + sorted[2]
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val flags = mutableListOf(true, false, true)
                var n = 0
                for (f in flags) if (f) n++
                flags[1] = !flags[1]
                val sorted = listOf(true, false, true).sorted()
                return "" + n + "," + flags[1] + "," + sorted[0] + "," + sorted[2]
            }
            """,
            kotlin,
        )
    }
}
