package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A Kotlin `Float` answers what a Float answers, EXECUTED under LuaJ.
 *
 * Kotlin's Float is IEEE binary32: `1.0f / 3` is 0.33333334 and `0.1f + 0.2f` is 0.3. Lua has only doubles, so every
 * Float arithmetic was computed and printed in double precision - 0.3333333333333333 and 0.30000000000000004 - a
 * different number, silently. Only the static type says a value is a Float, so core says so and each target rounds.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaFloatPrecisionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-float").toFile()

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

    private fun divided(): String {
        val third = 1.0f / 3
        return "$third"
    }

    private fun added(): String {
        val sum = 0.1f + 0.2f
        return "$sum"
    }

    private fun accumulated(): String {
        var total = 0.0f
        for (i in 1..10) total += 0.1f
        return "$total"
    }

    private fun narrowed(): String {
        val wide = 1.0 / 3
        val narrow = wide.toFloat()
        return "$narrow,${narrow * 3}"
    }

    @Test
    fun `toFloat narrows a Double`() {
        assertEquals(
            narrowed(),
            runProbe(
                """
                fun narrowed(): String {
                    val wide = 1.0 / 3
                    val narrow = wide.toFloat()
                    return "${'$'}narrow,${'$'}{narrow * 3}"
                }

                fun probe(): String = narrowed()
                """,
            ),
        )
    }

    @Test
    fun `a Float division answers a Float`() {
        assertEquals(divided(), runProbe(
            """
            fun divided(): String {
                val third = 1.0f / 3
                return "${'$'}third"
            }

            fun probe(): String = divided()
            """,
        ))
    }

    @Test
    fun `a Float sum answers a Float`() {
        assertEquals(added(), runProbe(
            """
            fun added(): String {
                val sum = 0.1f + 0.2f
                return "${'$'}sum"
            }

            fun probe(): String = added()
            """,
        ))
    }

    @Test
    fun `a Float accumulated in a loop keeps Float precision`() {
        assertEquals(accumulated(), runProbe(
            """
            fun accumulated(): String {
                var total = 0.0f
                for (i in 1..10) total += 0.1f
                return "${'$'}total"
            }

            fun probe(): String = accumulated()
            """,
        ))
    }
}
