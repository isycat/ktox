package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A `CharArray(n)` holds Kotlin's char ZERO, EXECUTED under LuaJ.
 *
 * Kotlin fills a new CharArray with '\u0000' - a character, whose code is 0 - and core's sized-factory registry gave
 * the empty string instead. So `CharArray(3)[0] == '\u0000'` answered false and `array[0].code` answered nothing,
 * silently: a slot that is empty is not a slot that holds NUL.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaCharArrayZeroTest {
    private fun run(source: String): String {
        val dir = Files.createTempDirectory("ktox-lua-char-array").toFile()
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
        val body = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n")
        return try {
            globals.load(body, "Test.lua").call()
            globals.get("probe").call().tojstring()
        } catch (e: Exception) {
            throw AssertionError("probe failed: ${e.message}\n--- Test.lua ---\n$body", e)
        }
    }

    @Test
    fun `a new CharArray holds the NUL character, not an empty one`() {
        val actual =
            run(
                """
                fun probe(): String {
                    val slots = CharArray(3)
                    slots[1] = 'x'
                    return "" + (slots[0] == '\u0000') + "," + slots[0].code + "," + slots[1] + "," + slots.size
                }
                """,
            )
        val slots = CharArray(3)
        slots[1] = 'x'
        assertEquals("" + (slots[0] == '\u0000') + "," + slots[0].code + "," + slots[1] + "," + slots.size, actual)
    }
}
