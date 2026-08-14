package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The String and Char surface answers what Kotlin answers.
 *
 * EXECUTED, all of it, because these fail in every register at once: a Char is a one-character
 * string that arithmetic cannot touch, a right fold reversed its lambda's parameters, an untyped
 * library throw walked straight past the author's catch clause, and `orEmpty()` on a String handed
 * back a TABLE that only failed further downstream.
 */
class LuaStringCharSurfaceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-string-char").toFile()

    private fun probe(cases: List<Pair<String, String>>) {
        val kotlin = cases.mapIndexed { i, (expr, _) -> "fun case$i(): String = $expr" }.joinToString("\n")
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(kotlin) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        val loaded = runCatching { globals.load(lua, "@Test.lua").call() }
        if (loaded.isFailure) {
            println("=== LUA ===\n$lua")
            throw AssertionError("LOAD FAILED: ${loaded.exceptionOrNull()?.message}")
        }
        val bad = StringBuilder()
        for ((i, case) in cases.withIndex()) {
            val (expr, want) = case
            val got =
                runCatching { globals.get("case$i").call().tojstring() }
                    .getOrElse { "!!RAISED: ${it.message?.take(120)}" }
            if (got != want) bad.append("\n  [$expr]  kotlin=$want  lua=$got")
        }
        if (bad.isNotEmpty()) {
            println("=== LUA ===\n$lua")
            assertEquals("", bad.toString(), "divergences")
        }
    }

    @Test
    fun `char arithmetic answers chars and distances`() {
        probe(
            listOf(
                "('z' - 'a').toString()" to "25",
                "('a' + 1).toString()" to "b",
                "('c' - 1).toString()" to "b",
                "'a'.code.toString()" to "97",
                "97.toChar().toString()" to "a",
            ),
        )
    }

    @Test
    fun `a string folds over its characters with its own seed`() {
        probe(
            listOf(
                "\"abc\".fold(\"\") { a, ch -> a + ch }" to "abc",
                "\"abc\".map { it }.joinToString(\"\")" to "abc",
                "\"abc\".toList().joinToString(\"\")" to "abc",
                "\"ab\".zip(\"cd\").joinToString(\"\") { (a, b) -> \"\" + a + b }" to "acbd",
            ),
        )
    }

    @Test
    fun `string members answer in strings`() {
        probe(
            listOf(
                "(null as String?).orEmpty()" to "",
                "\"kept\".orEmpty()" to "kept",
                "\"abc\".split(\"\").joinToString(\"|\")" to "|a|b|c|",
                "\"a,b\".split(\",\").joinToString(\"|\")" to "a|b",
            ),
        )
    }

    @Test
    fun `right folds take the element first`() {
        probe(
            listOf(
                "listOf(1, 2, 3).foldRight(\"\") { a, b -> b + a }" to "321",
                "listOf(1, 2, 3).reduceRight { a, b -> a * 10 + b }.toString()" to "33",
                "listOf(7).random().toString()" to "7",
                "emptyList<Int>().randomOrNull()?.toString() ?: \"none\"" to "none",
            ),
        )
    }

    @Test
    fun `a library throw reaches the catch clause its Kotlin names`() {
        probe(
            listOf(
                "try { listOf(1, 2).single().toString() } catch (e: IllegalArgumentException) { \"threw\" }" to "threw",
                "try { emptyList<Int>().single().toString() } catch (e: NoSuchElementException) { \"threw\" }" to "threw",
                "try { emptyList<Int>().reduce { a, b -> a + b }.toString() } catch (e: Exception) { \"threw\" }" to "threw",
                "try { mapOf(\"a\" to 1).getValue(\"b\").toString() } catch (e: NoSuchElementException) { \"threw\" }" to "threw",
            ),
        )
    }
    @Test
    fun `a string iterates its characters`() {
        probe(
            listOf(
                "run { var n = 0; for (ch in \"abc\") n += ch.code; n.toString() }" to "294",
                "run { var out = \"\"; for (ch in \"abc\") out += ch; out }" to "abc",
            ),
        )
    }

    @Test
    fun `a collection prints its contents`() {
        probe(
            listOf(
                "listOf(1, 2).toString()" to "[1, 2]",
                "\"v=${'$'}{listOf(1, 2)}\"" to "v=[1, 2]",
                "emptyList<Int>().toString()" to "[]",
                "mapOf(\"a\" to 1).toString()" to "{a=1}",
            ),
        )
    }
}
