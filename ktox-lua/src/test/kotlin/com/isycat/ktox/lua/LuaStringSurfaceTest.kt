package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * The String, Char and Triple surface a C++ probe found missing, EXECUTED under LuaJ for parity: lua answered every
 * case already. Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaStringSurfaceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-string-surface").toFile()

    private fun probe(source: String): String =
        runCatching {
            val transpiler = KotlinToLuaTranspiler()
            val lua =
                try {
                    val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                    transpiler.transpile(file, allSourceFiles = listOf(file))
                } finally {
                    transpiler.close()
                }
            val globals = JsePlatform.standardGlobals()
            globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
            runCatching {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, "Test.lua").call()
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message}\n$lua" }
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    @Test
    fun `compareTo orders as Kotlin's does`() {
        val expected = run {
            "" + "a".compareTo("B") + "|" + "abc".compareTo("abc") + "|" + "b".compareTo("a") + "|" + "ab".compareTo("abc")
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    return "" + "a".compareTo("B") + "|" + "abc".compareTo("abc") + "|" + "b".compareTo("a") + "|" + "ab".compareTo("abc")
                }
                """,
            ),
        )
    }

    @Test
    fun `equals, startsWith and endsWith with ignoreCase`() {
        val expected = run {
            "" + "Abc".equals("aBC", ignoreCase = true) + "|" + "Abc".equals("abd", ignoreCase = true) + "|" + "Hello".startsWith("he", ignoreCase = true) + "|" + "Hello".endsWith("LO", ignoreCase = true) + "|" + "Hello".startsWith("he")
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    return "" + "Abc".equals("aBC", ignoreCase = true) + "|" + "Abc".equals("abd", ignoreCase = true) + "|" + "Hello".startsWith("he", ignoreCase = true) + "|" + "Hello".endsWith("LO", ignoreCase = true) + "|" + "Hello".startsWith("he")
                }
                """,
            ),
        )
    }

    @Test
    fun `split with several delimiters`() {
        val expected = run {
            "a,b;c".split(",", ";").joinToString("|") + "/" + "a,,b".split(",").size + "/" + "x--y-z".split("--", "-").joinToString("|")
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    return "a,b;c".split(",", ";").joinToString("|") + "/" + "a,,b".split(",").size + "/" + "x--y-z".split("--", "-").joinToString("|")
                }
                """,
            ),
        )
    }

    @Test
    fun `replaceFirstChar`() {
        val expected = run {
            "kotlin".replaceFirstChar { it.uppercaseChar() } + "|" + "Kotlin".replaceFirstChar { it.lowercaseChar() } + "|" + "".replaceFirstChar { it.uppercaseChar() }
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    return "kotlin".replaceFirstChar { it.uppercaseChar() } + "|" + "Kotlin".replaceFirstChar { it.lowercaseChar() } + "|" + "".replaceFirstChar { it.uppercaseChar() }
                }
                """,
            ),
        )
    }

    @Test
    fun `a Char's predicates and conversions`() {
        val expected = run {
            "" + '7'.isDigit() + "|" + 'x'.isLetter() + "|" + ' '.isWhitespace() + "|" + 'A'.isUpperCase() + "|" + 'a'.isLowerCase() + "|" + '7'.digitToInt() + "|" + 'q'.uppercaseChar() + "|" + 'Q'.lowercaseChar() + "|" + 'x'.digitToIntOrNull()
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    return "" + '7'.isDigit() + "|" + 'x'.isLetter() + "|" + ' '.isWhitespace() + "|" + 'A'.isUpperCase() + "|" + 'a'.isLowerCase() + "|" + '7'.digitToInt() + "|" + 'q'.uppercaseChar() + "|" + 'Q'.lowercaseChar() + "|" + 'x'.digitToIntOrNull()
                }
                """,
            ),
        )
    }

    @Test
    fun `a String's map, filter, count and any`() {
        val expected = run {
            "abc".map { it.code }.joinToString(",") + "|" + "a1b2".filter { it.isDigit() } + "|" + "hello".count { it == 'l' } + "|" + "abc".any { it == 'b' }
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    return "abc".map { it.code }.joinToString(",") + "|" + "a1b2".filter { it.isDigit() } + "|" + "hello".count { it == 'l' } + "|" + "abc".any { it == 'b' }
                }
                """,
            ),
        )
    }
}
