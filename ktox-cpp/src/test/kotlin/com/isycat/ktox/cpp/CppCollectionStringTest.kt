package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A collection, a map or a pair turned into a string — by `+`, by a template, by `toString()` — EXECUTED under zig c++.
 *
 * The JS twin (JsCollectionStringTest) is where these printed JS's own spelling; this pins the same shapes here.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
@RunWith(CppProbeBatch::class)
class CppCollectionStringTest {
    private data class P(
        val x: Int,
    )

    private fun runProbe(source: String): String = source

    private fun assertProbe(
        expected: String,
        source: String,
    ) = CppExecutionHarness.assertProbe(source, expected)

    private fun probe(body: String): String = runProbe("data class P(val x: Int)\n\nfun probe(): String {\n$body\n}\n")

    @Test
    fun `a list after a string`() {
        val xs = listOf(1, 2).map { it * 2 }
        assertProbe("" + xs, probe("val xs = listOf(1, 2).map { it * 2 }\nreturn \"\" + xs"))
    }

    @Test
    fun `a list in a template`() {
        val xs = listOf(1, 2)
        assertProbe("v=$xs!", probe("val xs = listOf(1, 2)\nreturn \"v=\$xs!\""))
    }

    @Test
    fun `a map and a set`() {
        val m = mapOf("a" to 1, "b" to 2)
        val s = setOf(3, 4)
        assertProbe("m=" + m + " s=$s", probe("val m = mapOf(\"a\" to 1, \"b\" to 2)\nval s = setOf(3, 4)\nreturn \"m=\" + m + \" s=\$s\""))
    }

    @Test
    fun `nested lists and a list of strings`() {
        val nested = listOf(listOf(1), listOf())
        val words = listOf("a", "b")
        assertProbe(
            "" + nested + "|" + words,
            probe("val nested = listOf(listOf(1), listOf())\nval words = listOf(\"a\", \"b\")\nreturn \"\" + nested + \"|\" + words"),
        )
    }

    @Test
    fun `toString of a list and a map`() {
        val xs = mutableListOf(1)
        val m = mapOf(1 to "one")
        assertProbe(
            xs.toString() + "|" + m.toString(),
            probe("val xs = mutableListOf(1)\nval m = mapOf(1 to \"one\")\nreturn xs.toString() + \"|\" + m.toString()"),
        )
    }

    @Test
    fun `a null list`() {
        val xs: List<Int>? = null
        assertProbe("" + xs + "|$xs", probe("val xs: List<Int>? = null\nreturn \"\" + xs + \"|\$xs\""))
    }

    @Test
    fun `a list of data class values`() {
        val ps = listOf(P(1), P(2))
        assertProbe("" + ps, probe("val ps = listOf(P(1), P(2))\nreturn \"\" + ps"))
    }

    @Test
    fun `a pair and a triple`() {
        val p = "a" to 1
        val t = Triple(1, "b", true)
        assertProbe(
            "" + p + "|$t|" + p.toString(),
            probe("val p = \"a\" to 1\nval t = Triple(1, \"b\", true)\nreturn \"\" + p + \"|\$t|\" + p.toString()"),
        )
    }
}
