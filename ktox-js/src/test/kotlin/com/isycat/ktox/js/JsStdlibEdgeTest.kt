package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Standard-library edges where JS silently differed from Kotlin, EXECUTED on V8. `listOf(Int.MAX_VALUE, 1).sum()`
 * answered 2147483648 (Kotlin wraps: Int.MIN_VALUE) and `"abc".substring(0, 5)` answered "abc" (Kotlin throws
 * StringIndexOutOfBoundsException). The other cases run here for parity with C++, where they were gaps. Every
 * expected value is what the same Kotlin answers in this JVM.
 */
class JsStdlibEdgeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-stdlib-edge").toFile()

    private fun probe(source: String): String =
        runCatching {
            val transpiler = KotlinToJsTranspiler(useV8 = true)
            val js =
                try {
                    val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                    transpiler.transpile(file, allSourceFiles = listOf(file))
                } finally {
                    transpiler.close()
                }
            val result =
                V8TestEngine.run(
                    listOf("\"use strict\";", "var $ = { Msg: function () {} };", KtoxJsRuntime.all, js, "console.log(String(probe()));", "").joinToString(System.lineSeparator()),
                )
            if (result.exitCode == 0) result.output.trim() else "!! ${result.output.take(500)}\n--- js:\n$js"
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    @Test
    fun `an Int sum wraps at 32 bits`() {
        val expected = run {
            val wrapped = listOf(Int.MAX_VALUE, 1).sum()
            val wrappedOf = listOf(1, 2).sumOf { it * Int.MAX_VALUE }
            val doubles = listOf(1.5, 2.5).sum()
            val longs = listOf(1L, 2L).sum()
            val plain = listOf(1, 2, 3).sum()
            "${wrapped}|${wrappedOf}|${doubles}|${longs}|${plain}"
        }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val wrapped = listOf(Int.MAX_VALUE, 1).sum()
                    val wrappedOf = listOf(1, 2).sumOf { it * Int.MAX_VALUE }
                    val doubles = listOf(1.5, 2.5).sum()
                    val longs = listOf(1L, 2L).sum()
                    val plain = listOf(1, 2, 3).sum()
                    return "${'$'}{wrapped}|${'$'}{wrappedOf}|${'$'}{doubles}|${'$'}{longs}|${'$'}{plain}"
                }
                """,
            ),
        )
    }
}
