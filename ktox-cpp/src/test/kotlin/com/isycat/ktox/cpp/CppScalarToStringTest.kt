package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `toString()` on a number or a Boolean, EXECUTED under zig c++: its value is a string, whatever is done with it next.
 *
 * The JS twin (JsScalarToStringTest) is where a number stayed a number after `toString()`; this pins the same shapes
 * here.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
@RunWith(CppProbeBatch::class)
class CppScalarToStringTest {
    private fun probe(body: String): String = "fun probe(): String {\n$body\n}\n"

    @Test
    fun `two Ints turned into strings are joined, not added`() {
        val a = 1
        val b = 2
        CppExecutionHarness.assertProbe(
            probe("val a = 1\nval b = 2\nreturn a.toString() + b.toString()"),
            a.toString() + b.toString(),
        )
    }

    @Test
    fun `a number's string has a length and equals its text`() {
        val s = (40 + 2).toString()
        CppExecutionHarness.assertProbe(
            probe("val s = (40 + 2).toString()\nreturn \"\" + s.length + \",\" + (s == \"42\")"),
            "" + s.length + "," + (s == "42"),
        )
    }

    @Test
    fun `a number's string takes string functions`() {
        val n = 7
        CppExecutionHarness.assertProbe(
            probe("val n = 7\nreturn n.toString().padStart(3, '0')"),
            n.toString().padStart(3, '0'),
        )
    }

    @Test
    fun `a Boolean's string`() {
        val f = 3 > 4
        CppExecutionHarness.assertProbe(
            probe("val f = 3 > 4\nreturn f.toString() + f.toString().length"),
            f.toString() + f.toString().length,
        )
    }
}
