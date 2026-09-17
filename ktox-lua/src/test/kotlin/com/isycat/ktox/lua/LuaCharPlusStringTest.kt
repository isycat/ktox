package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `Char + String` is Kotlin's String plus, EXECUTED under LuaJ, while `Char + Int`, `Char - Int` and `Char - Char`
 * stay Char arithmetic.
 *
 * Core classified every `+` with a Char on the left as Char arithmetic, so `'a' + "bc"` became a character code plus a
 * string.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
class LuaCharPlusStringTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-char-plus-string").toFile()

    private fun runProbe(source: String): String {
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
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message} // $lua" }
    }

    @Test
    fun `a Char plus a String is the String`() {
        val c = 'a'
        val s = "bc"
        assertEquals(c + s, runProbe("fun probe(): String {\n    val c = 'a'\n    val s = \"bc\"\n    return c + s\n}\n"))
    }

    @Test
    fun `Char arithmetic stays arithmetic`() {
        val c = 'c'
        assertEquals(
            "" + (c + 1) + (c - 1) + (c - 'a'),
            runProbe("fun probe(): String {\n    val c = 'c'\n    return \"\" + (c + 1) + (c - 1) + (c - 'a')\n}\n"),
        )
    }
}
