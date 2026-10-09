package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A Kotlin map is a reference whose entries iterate in insertion order, EXECUTED under zig c++: passing, assigning,
 * storing or returning one shares the one map, a `val` holding a mutable map can still change it, and its entries come
 * out in the order their keys were first put. Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppMapReferenceTest {
    private class Holder(val m: MutableMap<String, Int>)

    private fun putOne(m: MutableMap<String, Int>) {
        m["one"] = 1
    }

    @Test
    fun `a mutable map passed to a function is the caller's map`() {
        val m = mutableMapOf<String, Int>()
        putOne(m)
        CppExecutionHarness.assertProbe(
            """
            fun putOne(m: MutableMap<String, Int>) {
                m["one"] = 1
            }

            fun probe(): String {
                val m = mutableMapOf<String, Int>()
                putOne(m)
                return "" + m.size + "|" + m.containsKey("one")
            }
            """,
            "" + m.size + "|" + m.containsKey("one"),
        )
    }

    @Test
    fun `a map assigned to a second name, a read-only view and a constructor share it`() {
        val a = mutableMapOf<String, Int>()
        val b = a
        val view: Map<String, Int> = a
        val h = Holder(a)
        b["x"] = 1
        h.m["y"] = 2
        a["z"] = 3
        val kotlin =
            "" + a.size + "|" + view.size + "|" + h.m.size + "|" + view.containsKey("y") + "|" + b.containsKey("z")
        CppExecutionHarness.assertProbe(
            """
            class Holder(val m: MutableMap<String, Int>)

            fun probe(): String {
                val a = mutableMapOf<String, Int>()
                val b = a
                val view: Map<String, Int> = a
                val h = Holder(a)
                b["x"] = 1
                h.m["y"] = 2
                a["z"] = 3
                return "" + a.size + "|" + view.size + "|" + h.m.size + "|" + view.containsKey("y") + "|" + b.containsKey("z")
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a map iterates in the order its keys were first put`() {
        val m = mutableMapOf<String, Int>()
        m["zebra"] = 1
        m["apple"] = 2
        m["mango"] = 3
        m["kiwi"] = 4
        m["banana"] = 5
        m["cherry"] = 6
        m["apple"] = 7
        var order = ""
        for ((k, v) in m) order = order + k + "=" + v + ","
        val keys = m.keys.joinToString(",")
        val grouped = listOf("ccc", "a", "bb", "dd", "e", "fff").groupBy { it.length }
        var groups = ""
        for ((k, v) in grouped) groups = groups + k + ":" + v.size + ","
        val kotlin = order + "|" + keys + "|" + groups
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val m = mutableMapOf<String, Int>()
                m["zebra"] = 1
                m["apple"] = 2
                m["mango"] = 3
                m["kiwi"] = 4
                m["banana"] = 5
                m["cherry"] = 6
                m["apple"] = 7
                var order = ""
                for ((k, v) in m) order = order + k + "=" + v + ","
                val keys = m.keys.joinToString(",")
                val grouped = listOf("ccc", "a", "bb", "dd", "e", "fff").groupBy { it.length }
                var groups = ""
                for ((k, v) in grouped) groups = groups + k + ":" + v.size + ","
                return order + "|" + keys + "|" + groups
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `plus and minus leave the map they read alone, and maps compare in any order`() {
        val m = mutableMapOf<String, Int>("a" to 1, "b" to 2)
        val more = m + ("c" to 3)
        val less = m - "a"
        val same = mapOf<String, Int>("x" to 1, "y" to 2) == mapOf<String, Int>("y" to 2, "x" to 1)
        val kotlin = "" + m.size + "|" + more.size + "|" + less.size + "|" + same
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                val m = mutableMapOf<String, Int>("a" to 1, "b" to 2)
                val more = m + ("c" to 3)
                val less = m - "a"
                val same = mapOf<String, Int>("x" to 1, "y" to 2) == mapOf<String, Int>("y" to 2, "x" to 1)
                return "" + m.size + "|" + more.size + "|" + less.size + "|" + same
            }
            """,
            kotlin,
        )
    }
}
