package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A Char's `++`/`--` is the next or previous character, EXECUTED under LuaJ.
 *
 * A Char is a one-character string here, so lua's own `+` refused `c = c + 1` ("attempt to perform arithmetic on
 * string") where a Char's `+ 1` was already rendered as byte arithmetic. Core names the step
 * (CHAR_ARITHMETIC inc/dec) beside the binary kinds and every target spells it; a step whose value is read answers
 * the old or new character as any step does. Js/CppCharStepTest run the same shapes.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaCharStepTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-char-step").toFile()

    private fun probeFile(source: String): String {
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
        }.getOrElse { "!! ${it.message}" }
    }

    @Test
    fun `a char steps, computes and ranges as Kotlin does`() {
        var c = 'a'
        c++
        val d = c + 1
        val e = 'z' - 'a'
        val range = ('a'..'e').joinToString("")
        var f = 'm'
        val old = f++
        val new = --f
        var g = 'q'
        g--
        val code = c.code
        var walked = ""
        for (k in 'a'..'c') walked += k
        assertEquals(
            "$c|$d|$e|$range|$old|$f|$new|$g|$code|$walked|${c == 'b'}",
            probeFile(
                """
                fun probe(): String {
                    var c = 'a'
                    c++
                    val d = c + 1
                    val e = 'z' - 'a'
                    val range = ('a'..'e').joinToString("")
                    var f = 'm'
                    val old = f++
                    val new = --f
                    var g = 'q'
                    g--
                    val code = c.code
                    var walked = ""
                    for (k in 'a'..'c') walked += k
                    return "${'$'}c|${'$'}d|${'$'}e|${'$'}range|${'$'}old|${'$'}f|${'$'}new|${'$'}g|${'$'}code|${'$'}walked|${'$'}{c == 'b'}"
                }
                """,
            ),
        )
    }
}
