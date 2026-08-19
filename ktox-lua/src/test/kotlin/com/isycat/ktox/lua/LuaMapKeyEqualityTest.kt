package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `map == map` finds a RECORD key by value.
 *
 * EXECUTED, because ktox_deepEquals looked the key up as `b[k]` — identity for a table key — so
 * two maps holding the same record key answered false while the sets right beside them compared
 * true (their leg walks members with `==`, which the emitted `__eq` serves).
 */
class LuaMapKeyEqualityTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-map-key-equality").toFile()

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
    fun `map equality finds record keys by value`() {
        assertEquals(
            "true/false/false",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val same = mapOf(P(1) to "x") == mapOf(P(1) to "x")
                    val differentKey = mapOf(P(1) to "x") == mapOf(P(2) to "x")
                    val differentValue = mapOf(P(1) to "x") == mapOf(P(1) to "y")
                    return "${'$'}same/${'$'}differentKey/${'$'}differentValue"
                }
                """,
            ),
        )
    }

    @Test
    fun `scalar-keyed map equality is unaffected`() {
        assertEquals(
            "true/false",
            probe(
                """
                fun probe(): String {
                    val same = mapOf("a" to 1) == mapOf("a" to 1)
                    val differs = mapOf("a" to 1) == mapOf("b" to 1)
                    return "${'$'}same/${'$'}differs"
                }
                """,
            ),
        )
    }
}
