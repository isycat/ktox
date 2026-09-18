package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A numeric type's CONSTANTS, EXECUTED under LuaJ.
 *
 * `Int.MAX_VALUE`, `Double.NaN` and their kin are members of a type no VM has: the emitted code read `Int.MAX_VALUE`
 * and `Double.NaN` verbatim, which in lua is an index into a nil global ("attempt to index a nil value"). Core has
 * every one of these values ([com.isycat.ktox.core.KotlinMetadata.NUMERIC_TYPE_CONSTANTS]) and decides WHICH value a
 * read answers; each language renders it (the twins are JsNumericConstantTest and CppNumericConstantTest).
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaNumericConstantTest {
    private fun run(source: String): String {
        val dir = Files.createTempDirectory("ktox-lua-numeric-constant").toFile()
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
    fun `an integer type's bounds and sizes are its own`() {
        val actual =
            run(
                """
                fun probe(): String =
                    "" + Int.MAX_VALUE + "," + Int.MIN_VALUE + "," + Int.SIZE_BITS + "," + Int.SIZE_BYTES +
                        "," + Short.MAX_VALUE + "," + Short.MIN_VALUE + "," + Byte.MAX_VALUE + "," + Byte.MIN_VALUE
                """,
            )
        val expected =
            "" + Int.MAX_VALUE + "," + Int.MIN_VALUE + "," + Int.SIZE_BITS + "," + Int.SIZE_BYTES +
                "," + Short.MAX_VALUE + "," + Short.MIN_VALUE + "," + Byte.MAX_VALUE + "," + Byte.MIN_VALUE
        assertEquals(expected, actual)
    }

    @Test
    fun `a NaN and the infinities are the language's own`() {
        val actual =
            run(
                """
                fun probe(): String {
                    val nan = Double.NaN
                    return "" + (nan != nan) + "," + (Double.POSITIVE_INFINITY > 0.0) +
                        "," + (Double.NEGATIVE_INFINITY < 0.0) + "," + (1.0 / Double.POSITIVE_INFINITY == 0.0) +
                        "," + (Float.POSITIVE_INFINITY > 0.0f)
                }
                """,
            )
        val nan = Double.NaN
        val expected =
            "" + (nan != nan) + "," + (Double.POSITIVE_INFINITY > 0.0) +
                "," + (Double.NEGATIVE_INFINITY < 0.0) + "," + (1.0 / Double.POSITIVE_INFINITY == 0.0) +
                "," + (Float.POSITIVE_INFINITY > 0.0f)
        assertEquals(expected, actual)
    }
}
