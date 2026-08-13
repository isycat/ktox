package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `mapNotNull` DROPS the entries whose lambda answered null, however that lambda is written.
 *
 * EXECUTED, because the shape that matters here — `mapNotNull { k -> map[k]?.let { k to it } }`
 * followed by a destructuring `filter`/`map` — is one a chain rewrite can fuse into a single filter,
 * and a fusion that drops the null test turns "skip what is not in the table" into a hard failure on
 * the first key that is missing.
 */
class LuaMapNotNullChainTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-mapnotnull").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun probe(lua: String): String {
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a key the table does not carry is dropped, not asserted on`() {
        val lua =
            transpile(
                """
                class Move(val power: Int)

                val moves: Map<String, Move> = mapOf("tackle" to Move(40), "growl" to Move(0))

                fun damaging(keys: List<String>): List<String> =
                    keys
                        .mapNotNull { k -> moves[k]?.let { k to it } }
                        .filter { (_, data) -> data.power > 0 }
                        .map { (k) -> k }

                fun probe(): String = damaging(listOf("tackle", "nosuchmove", "growl")).joinToString(",")
                """,
            )

        assertEquals("tackle", probe(lua), "the missing key was not dropped:\n$lua")
    }

    @Test
    fun `the pair a mapNotNull built survives into the next stage`() {
        val lua =
            transpile(
                """
                class Move(val power: Int)

                val moves: Map<String, Move> = mapOf("tackle" to Move(40), "gust" to Move(40))

                fun named(keys: List<String>): List<String> =
                    keys
                        .mapNotNull { k -> moves[k]?.let { k to it } }
                        .map { (k, data) -> "${'$'}k:${'$'}{data.power}" }

                fun probe(): String = named(listOf("tackle", "missing", "gust")).joinToString(",")
                """,
            )

        assertEquals("tackle:40,gust:40", probe(lua), "the built pair did not survive the chain:\n$lua")
    }
}
