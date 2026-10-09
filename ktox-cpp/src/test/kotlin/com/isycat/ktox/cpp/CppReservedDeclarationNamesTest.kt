package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Names Kotlin allows and C++ does not, EXECUTED under zig c++.
 *
 * A top-level `fun delete()`, `fun template()` or `val new` is a declaration C++ cannot parse. Core renames
 * top-level functions and properties named with a reserved word the way it renames locals, references included.
 * A top-level `val log` or `fun abs` is a fine C++ declaration that REDEFINES the C library's global of the name
 * (`::log` from `<cmath>`) or overloads it into ambiguity: those rename for C++ too, and for C++ only.
 */
@RunWith(CppProbeBatch::class)
class CppReservedDeclarationNamesTest {
    @Test
    fun `a top-level declaration keeps a name only another target reserves`() {
        // `repeat` is a lua keyword and `yield` a JS one; C++ carries both, so neither renames here.
        CppExecutionHarness.assertProbe(
            """
            fun repeat(): Int = 7

            fun yield(): Int = 8

            fun probe(): String = "" + repeat() + "|" + yield()
            """,
            "7|8",
        )
    }

    @Test
    fun `a top-level name the C library's global namespace already has renames`() {
        // `log`, `exp`, `time`, `rand`, `remove`, `exit` and `abs` are `::log` ... `::abs` through the runtime header's
        // includes; a local of the name would only shadow them.
        CppExecutionHarness.assertProbe(
            """
            val log = 3
            val time = 7
            val exp = 2
            val rand = 5
            var remove = 1
            fun exit(n: Int): Int = n + log
            fun abs(n: Int): Int = n * 2

            fun probe(): String {
                remove = remove + 1
                val time = 9
                return "${'$'}{log}|${'$'}{time}|${'$'}{exp}|${'$'}{rand}|${'$'}{remove}|${'$'}{exit(1)}|${'$'}{abs(-4)}"
            }
            """,
            "3|9|2|5|2|4|-8",
        )
    }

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
