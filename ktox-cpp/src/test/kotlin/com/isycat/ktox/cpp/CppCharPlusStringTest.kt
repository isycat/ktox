package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * `Char + String` is Kotlin's String plus, EXECUTED under zig c++, while `Char + Int`, `Char - Int` and `Char - Char`
 * stay Char arithmetic.
 *
 * The JS and lua twins (JsCharPlusStringTest, LuaCharPlusStringTest) are where core's Char arithmetic took
 * `'a' + "bc"`; this pins the same shapes here.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppCharPlusStringTest {
    @Test
    fun `a Char plus a String is the String`() {
        val c = 'a'
        val s = "bc"
        CppExecutionHarness.assertProbe(
            "fun probe(): String {\n    val c = 'a'\n    val s = \"bc\"\n    return c + s\n}\n",
            c + s,
        )
    }

    @Test
    fun `Char arithmetic stays arithmetic`() {
        val c = 'c'
        CppExecutionHarness.assertProbe(
            "fun probe(): String {\n    val c = 'c'\n    return \"\" + (c + 1) + (c - 1) + (c - 'a')\n}\n",
            "" + (c + 1) + (c - 1) + (c - 'a'),
        )
    }
}
