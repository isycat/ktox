package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `+`/`-` CHAINS over collections: `m1 + m2 + m3` nests, so the outer operator's left operand is
 * the inner chain — an expression the factory/type sniffs could not name. Lists got the chain case
 * in #202; maps and sets never did, so a chained `mapOf(a) + mapOf(b) + mapOf(c)` lowered its
 * SECOND `+` to lua arithmetic on two tables (KTOX-ISSUES #276), and a set chain fell into list
 * concat, which does not dedupe. EXECUTED, with every expected value produced by the real Kotlin
 * stdlib in the test JVM — parity by construction.
 */
class LuaCollectionPlusChainTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-plus-chain").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun probe(source: String): String {
        val globals = JsePlatform.standardGlobals()
        globals.load(transpile(source), "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a map plus chain merges every operand`() {
        assertEquals(
            (mapOf("a" to 1) + mapOf("b" to 2) + mapOf("c" to 3))
                .let { "${it.size}:${it["a"]},${it["b"]},${it["c"]}" },
            probe(
                """
                fun probe(): String {
                    val m: Map<String, Int> = mapOf("a" to 1) + mapOf("b" to 2) + mapOf("c" to 3)
                    return "${'$'}{m.size}:${'$'}{m["a"]},${'$'}{m["b"]},${'$'}{m["c"]}"
                }
                """,
            ),
        )
    }

    @Test
    fun `a map chain takes a trailing pair`() {
        assertEquals(
            (mapOf("a" to 1) + mapOf("b" to 2) + ("d" to 4)).let { "${it.size}:${it["d"]}" },
            probe(
                """
                fun probe(): String {
                    val m: Map<String, Int> = mapOf("a" to 1) + mapOf("b" to 2) + ("d" to 4)
                    return "${'$'}{m.size}:${'$'}{m["d"]}"
                }
                """,
            ),
        )
    }

    @Test
    fun `a minus after a map plus drops the key`() {
        assertEquals(
            (mapOf("a" to 1, "z" to 26) + mapOf("d" to 4) - "a").let { "${it.size}:${it["a"]},${it["d"]}" },
            probe(
                """
                fun probe(): String {
                    val m: Map<String, Int> = mapOf("a" to 1, "z" to 26) + mapOf("d" to 4) - "a"
                    return "${'$'}{m.size}:${'$'}{m["a"]},${'$'}{m["d"]}"
                }
                """,
            ),
        )
    }

    @Test
    fun `a set plus chain dedupes like Kotlin`() {
        assertEquals(
            (setOf(1, 2) + setOf(2, 3) + 3).joinToString(","),
            probe(
                """
                fun probe(): String = (setOf(1, 2) + setOf(2, 3) + 3).joinToString(",")
                """,
            ),
        )
    }

    @Test
    fun `a plus after a set minus keeps set semantics`() {
        assertEquals(
            (setOf(1, 2, 3) - 1 + 9).joinToString(","),
            probe(
                """
                fun probe(): String = (setOf(1, 2, 3) - 1 + 9).joinToString(",")
                """,
            ),
        )
    }

    @Test
    fun `a plus after a list minus appends`() {
        assertEquals(
            (listOf(1, 2, 1) - 1 + 9).joinToString(","),
            probe(
                """
                fun probe(): String = (listOf(1, 2, 1) - 1 + 9).joinToString(",")
                """,
            ),
        )
    }

    @Test
    fun `chained map plus emits nested helpers, numeric addition stays raw`() {
        val lua =
            transpile(
                """
                fun chained(): Map<String, Int> = mapOf("a" to 1) + mapOf("b" to 2) + mapOf("c" to 3)

                fun counted(a: Int, b: Int, c: Int): Int = a + b + c
                """,
            )
        val chained = lua.substringAfter("function chained").substringBefore("\nend")
        assertTrue(chained.contains("ktox_mapPlusMap(ktox_mapPlusMap("), "the outer + must nest the inner:\n$lua")
        assertFalse(chained.contains(") + "), "no map operand may reach a lua addition:\n$lua")
        val counted = lua.substringAfter("function counted").substringBefore("\nend")
        assertTrue(counted.contains("return ktox_wrap32(ktox_wrap32(a + b) + c)"), "numeric addition must stay `+`:\n$lua")
    }
}
