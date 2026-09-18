package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A `CharArray(n)` holds Kotlin's char ZERO, EXECUTED on the V8 Panorama runs.
 *
 * Kotlin fills a new CharArray with the character whose code is 0, and core's sized-factory registry gave the empty
 * string, so a slot read as empty rather than as NUL (the lua twin is LuaCharArrayZeroTest). A Char literal's
 * unicode escape is written here as the character it names, too.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class JsCharArrayZeroTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-char-array").toFile()

    private fun run(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val result = V8TestEngine.run(listOf(KtoxJsRuntime.all, js, "console.log(String(probe()));").joinToString("\n"))
        return if (result.exitCode == 0) result.output.trim() else error("probe failed:\n${result.output}\n$js")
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
