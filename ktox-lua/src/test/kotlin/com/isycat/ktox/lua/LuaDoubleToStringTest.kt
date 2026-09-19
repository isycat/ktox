package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A Double becomes a string the way KOTLIN writes one, EXECUTED under LuaJ.
 *
 * Lua has one number type, and its `tostring` writes a whole-valued double without a fraction: `"" + 1.0` answered "1"
 * where Kotlin answers "1.0", and an average that lands on a round number printed as an integer. Nothing said
 * anything; only the static type says which it is, and the frontend knows it.
 *
 * Every expected value is what the same Kotlin answers in this JVM. A NEGATIVE zero is left out: this suite's VM
 * cannot hold one (LuaNumericCompareToTest pins that), while the game's LuaJIT can, and ktox_tostring_double writes
 * "-0.0" for it there.
 */
class LuaDoubleToStringTest {
    private fun run(source: String): String {
        val dir = Files.createTempDirectory("ktox-lua-double-tostring").toFile()
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(dir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
                dir.deleteRecursively()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        globals.load(checkNotNull(javaClass.getResource("/ktox_math.lua")).readText(), "ktox_math.lua").call()
        val body = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n")
        return try {
            globals.load(body, "Test.lua").call()
            globals.get("probe").call().tojstring()
        } catch (e: Exception) {
            throw AssertionError("probe failed: ${e.message}\n--- Test.lua ---\n$body", e)
        }
    }

    @Test
    fun `a whole-valued Double keeps its fraction, and an Int does not gain one`() {
        val actual =
            run(
                """
                fun probe(): String {
                    val whole = 1.0
                    val third = 2.5
                    val counted = 4
                    val averaged = 10.0 / 5
                    return "" + whole + "," + third + "," + counted + "," + averaged + "," + whole.toString()
                }
                """,
            )
        val whole = 1.0
        val third = 2.5
        val counted = 4
        val averaged = 10.0 / 5
        val expected = "" + whole + "," + third + "," + counted + "," + averaged + "," + whole.toString()
        assertEquals(expected, actual)
    }

    @Test
    fun `the shape Kotlin uses at each magnitude, and the values with no digits`() {
        val actual =
            run(
                """
                fun probe(): String =
                    "" + 0.0 + "," + 0.001 + "," + 0.0001 + "," + 1.5e-7 + "," + 9999999.0 +
                        "," + 1.0e7 + "," + 1.0e20 + "," + 0.1 + "," + (1.0 / 3) +
                        "|" + (0.0 / 0.0) + "," + (1.0 / 0.0) + "," + (-1.0 / 0.0)
                """,
            )
        val expected =
            "" + 0.0 + "," + 0.001 + "," + 0.0001 + "," + 1.5e-7 + "," + 9999999.0 +
                "," + 1.0e7 + "," + 1.0e20 + "," + 0.1 + "," + (1.0 / 3) +
                "|" + (0.0 / 0.0) + "," + (1.0 / 0.0) + "," + (-1.0 / 0.0)
        assertEquals(expected, actual)
    }

    @Test
    fun `a Double inside a collection keeps its fraction`() {
        val actual =
            run(
                """
                fun probe(): String {
                    val values = listOf(1.0, 2.5, 3.0)
                    val byName = mapOf("a" to 1.0)
                    val pair = 1.0 to 2.0
                    return "" + values + "," + byName + "," + pair + "," + values.joinToString("|")
                }
                """,
            )
        val values = listOf(1.0, 2.5, 3.0)
        val byName = mapOf("a" to 1.0)
        val pair = 1.0 to 2.0
        assertEquals("" + values + "," + byName + "," + pair + "," + values.joinToString("|"), actual)
    }
}
