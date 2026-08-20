package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Collection members that ask whether two elements are EQUAL ask Kotlin's question, not lua's.
 *
 * EXECUTED, because every wrong answer here is a plausible one: `list - list` handed back the
 * receiver whole as a "filtered" copy, and `distinct()` kept both of two equal values while
 * `setOf` and `contains` — in the same runtime — agreed they were one.
 */
class LuaCollectionElementEqualityTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-collection-equality").toFile()

    private fun probe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `subtracting a list removes its elements`() {
        assertEquals(
            "2",
            probe(
                """
                fun probe(): String = (listOf(1, 2, 3) - listOf(1, 3)).joinToString(",")
                """,
            ),
        )
    }

    @Test
    fun `subtracting a set removes its elements`() {
        assertEquals(
            "2,3",
            probe(
                """
                fun probe(): String = (setOf(1, 2, 3) - setOf(1)).joinToString(",")
                """,
            ),
        )
    }

    @Test
    fun `subtracting a single element removes only the first occurrence`() {
        // This pin used to expect "2" — the author's recollection, not Kotlin's answer: the
        // single-element `minus` drops the FIRST occurrence and keeps the rest.
        assertEquals(
            (listOf(1, 2, 1) - 1).joinToString(","),
            probe(
                """
                fun probe(): String = (listOf(1, 2, 1) - 1).joinToString(",")
                """,
            ),
        )
    }

    @Test
    fun `subtracting data class instances compares by value`() {
        assertEquals(
            "2",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String = (listOf(P(1), P(2)) - listOf(P(1))).joinToString(",") { it.a.toString() }
                """,
            ),
        )
    }

    @Test
    fun `distinct de-dups equal data class instances`() {
        assertEquals(
            "2",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(1), P(2)).distinct().size.toString()
                """,
            ),
        )
    }

    @Test
    fun `distinct still de-dups plain values`() {
        assertEquals(
            "1,2,3",
            probe(
                """
                fun probe(): String = listOf(1, 1, 2, 3, 2).distinct().joinToString(",")
                """,
            ),
        )
    }
}
