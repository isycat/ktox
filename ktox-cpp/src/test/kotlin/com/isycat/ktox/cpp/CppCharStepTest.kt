package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A Char's `++`/`--`, its `code` and its arithmetic, EXECUTED under zig c++.
 *
 * The twin of LuaCharStepTest. A C++ char steps by itself; what it lacked was `code`, which core stamps as a Char
 * member (CHAR_MEMBER) and C++ now widens. Every expected value is what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppCharStepTest {
    @Test
    fun `a char steps, computes and ranges as Kotlin does`() {
        var c = 'a'
        c++
        val d = c + 1
        val e = 'z' - 'a'
        val range = ('a'..'e').joinToString("")
        var f = 'm'
        val old = f++
        val new = --f
        var g = 'q'
        g--
        val code = c.code
        var walked = ""
        for (k in 'a'..'c') walked += k
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                var c = 'a'
                c++
                val d = c + 1
                val e = 'z' - 'a'
                val range = ('a'..'e').joinToString("")
                var f = 'm'
                val old = f++
                val new = --f
                var g = 'q'
                g--
                val code = c.code
                var walked = ""
                for (k in 'a'..'c') walked += k
                return "${'$'}c|${'$'}d|${'$'}e|${'$'}range|${'$'}old|${'$'}f|${'$'}new|${'$'}g|${'$'}code|${'$'}walked|${'$'}{c == 'b'}"
            }
            """,
            "$c|$d|$e|$range|$old|$f|$new|$g|$code|$walked|${c == 'b'}",
        )
    }
}
