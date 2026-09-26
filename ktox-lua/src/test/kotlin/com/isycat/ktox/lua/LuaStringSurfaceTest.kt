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

    @Test
    fun `a Pair compares by its parts`() {
        val expected = run {
            val p = Pair("a", 1)
            val same = p == Pair("a", 1)
            val other = p != Pair("a", 2)
            val nested = listOf(Pair(1, 2)) == listOf(Pair(1, 2))
            val found = listOf(Pair("x", 1), Pair("y", 2)).indexOf(Pair("y", 2))
            val contains = listOf(Pair(1, 1)).contains(Pair(1, 1))
            val infix = ("a" to 1) == p
            val zipped = listOf(1, 2).zip(listOf("a", "b")).contains(Pair(2, "b"))
            val parted = listOf(1, 2, 3).partition { it > 1 } == Pair(listOf(2, 3), listOf(1))
            val printed = listOf(Pair(1, "x")).toString() + "|" + (2 to 3).toString()
            val distinct = listOf(Pair(1, 1), Pair(1, 1), Pair(1, 2)).distinct().size
            val parts = p.first + p.second + "|" + (p.component1() + p.component2())
            "${same}|${other}|${nested}|${found}|${contains}|${infix}|${zipped}|${parted}|${printed}|${distinct}|${parts}"
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val p = Pair("a", 1)
                    val same = p == Pair("a", 1)
                    val other = p != Pair("a", 2)
                    val nested = listOf(Pair(1, 2)) == listOf(Pair(1, 2))
                    val found = listOf(Pair("x", 1), Pair("y", 2)).indexOf(Pair("y", 2))
                    val contains = listOf(Pair(1, 1)).contains(Pair(1, 1))
                    val infix = ("a" to 1) == p
                    val zipped = listOf(1, 2).zip(listOf("a", "b")).contains(Pair(2, "b"))
                    val parted = listOf(1, 2, 3).partition { it > 1 } == Pair(listOf(2, 3), listOf(1))
                    val printed = listOf(Pair(1, "x")).toString() + "|" + (2 to 3).toString()
                    val distinct = listOf(Pair(1, 1), Pair(1, 1), Pair(1, 2)).distinct().size
                    val parts = p.first + p.second + "|" + (p.component1() + p.component2())
                    return "${'$'}{same}|${'$'}{other}|${'$'}{nested}|${'$'}{found}|${'$'}{contains}|${'$'}{infix}|${'$'}{zipped}|${'$'}{parted}|${'$'}{printed}|${'$'}{distinct}|${'$'}{parts}"
                }
                """,
            ),
        )
    }

    @Test
    fun `a Triple's members and printed form`() {
        val expected = run {
            val t = Triple(1, "b", 2.5)
            val (x, y, z) = t
            "" + t.first + t.second + t.third + "|" + t.toString() + "|" + x + y + z + "|" + (t == Triple(1, "b", 2.5))
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val t = Triple(1, "b", 2.5)
                    val (x, y, z) = t
                    return "" + t.first + t.second + t.third + "|" + t.toString() + "|" + x + y + z + "|" + (t == Triple(1, "b", 2.5))
                }
                """,
            ),
        )
    }
}
