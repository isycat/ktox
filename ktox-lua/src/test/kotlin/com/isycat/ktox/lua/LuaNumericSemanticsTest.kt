package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Numeric semantics where a double-only target silently differed from Kotlin, EXECUTED under LuaJ.
 *
 * `3000000000L.toInt()` is -1294967296 in Kotlin (a Long's conversion keeps the low 32 bits) and was 2147483647 here
 * (the runtime saturated it as it rightly saturates a Double's). Js/CppNumericSemanticsTest run the same shapes.
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaNumericSemanticsTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-numeric-semantics").toFile()

    private fun probe(source: String): String =
        runCatching {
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
            runCatching {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, "Test.lua").call()
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message}\n$lua" }
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    @Test
    fun `remainder and division operators on negatives`() {
        val a = -7
        val b = 3
        val c = 7
        val d = -3
        val x = -7.5
        val y = 7.5
        assertEquals(
            "${a % b}|${c % d}|${a / b}|${c / d}|${x % 2}|${y % -2}|${a % -3}|${-8 / 3}",
            probe(
                """
                fun probe(): String {
                    val a = -7
                    val b = 3
                    val c = 7
                    val d = -3
                    val x = -7.5
                    val y = 7.5
                    return "${'$'}{a % b}|${'$'}{c % d}|${'$'}{a / b}|${'$'}{c / d}|${'$'}{x % 2}|${'$'}{y % -2}|${'$'}{a % -3}|${'$'}{-8 / 3}"
                }
                """,
            ),
        )
    }

    @Test
    fun `conversions`() {
        val n = -3.7
        val p = 3.7
        val big = 3000000000L
        val huge = 1e10
        val neg = -1e10
        assertEquals(
            "${n.toInt()}|${p.toInt()}|${big.toInt()}|${huge.toInt()}|${neg.toInt()}|${n.toLong()}|${(65).toChar()}|${'A'.code}|${(-3000000000L).toInt()}|${4294967297L.toInt()}|${big.toShort()}|${big.toByte()}|${70000.toShort()}|${300.toByte()}",
            probe(
                """
                fun probe(): String {
                    val n = -3.7
                    val p = 3.7
                    val big = 3000000000L
                    val huge = 1e10
                    val neg = -1e10
                    return "${'$'}{n.toInt()}|${'$'}{p.toInt()}|${'$'}{big.toInt()}|${'$'}{huge.toInt()}|${'$'}{neg.toInt()}|${'$'}{n.toLong()}|${'$'}{(65).toChar()}|${'$'}{'A'.code}|${'$'}{(-3000000000L).toInt()}|${'$'}{4294967297L.toInt()}|${'$'}{big.toShort()}|${'$'}{big.toByte()}|${'$'}{70000.toShort()}|${'$'}{300.toByte()}"
                }
                """,
            ),
        )
    }

    @Test
    fun `rounding`() {
        assertEquals(
            "${round(2.5)}|${round(3.5)}|${round(-2.5)}|${2.5.roundToInt()}|${(-2.5).roundToInt()}|${3.5.roundToInt()}|${2.5.roundToLong()}|${0.5.roundToInt()}|${(-0.5).roundToInt()}",
            probe(
                """
                import kotlin.math.round
                import kotlin.math.roundToInt
                import kotlin.math.roundToLong

                fun probe(): String {
                    return "${'$'}{round(2.5)}|${'$'}{round(3.5)}|${'$'}{round(-2.5)}|${'$'}{2.5.roundToInt()}|${'$'}{(-2.5).roundToInt()}|${'$'}{3.5.roundToInt()}|${'$'}{2.5.roundToLong()}|${'$'}{0.5.roundToInt()}|${'$'}{(-0.5).roundToInt()}"
                }
                """,
            ),
        )
    }

}
