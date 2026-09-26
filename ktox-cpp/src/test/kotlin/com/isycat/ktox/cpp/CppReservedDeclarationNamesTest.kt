package com.isycat.ktox.cpp

import kotlin.test.Test

/**
 * Names Kotlin allows and C++ does not, EXECUTED under zig c++.
 *
 * A top-level `fun delete()`, `fun template()` or `val new` is a declaration C++ cannot parse. Core renames
 * top-level functions and properties named with a reserved word the way it renames locals, references included.
 */
class CppReservedDeclarationNamesTest {
    @Test
    fun `reserved-word top-level declarations and a ktox-named local compile`() {
        CppExecutionHarness.assertProbe(
            """
            fun delete(): Int = 7

            fun template(): Int = 4

            val new: Int = 3

            fun probe(): String {
                val ktox_tostring = 5
                return "" + delete() + "|" + new + "|" + template() + "|" + ktox_tostring
            }
            """,
            "7|3|4|5",
        )
    }
}
