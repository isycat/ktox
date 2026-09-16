package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `+=` and `-=` on a MutableList change THAT list, transpiled and EXECUTED on V8 against what the real Kotlin stdlib
 * answers in this JVM. Kotlin resolves them to plusAssign/minusAssign — an add and a remove in place — so every name
 * holding the list sees the change. The emission rebound the name to `xs.concat(x)`, a NEW array, so a list reached
 * through a second name, a field or a parameter never saw the write, and a `val` local (emitted `const`) threw
 * `TypeError: Assignment to constant variable`.
 */
class JsListPlusAssignTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-list-plusassign").toFile()

    private fun runProbe(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script = "\"use strict\";\n" + KtoxJsRuntime.all + "\n" + js + "\nconsole.log(String(probe()));\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n\n$js")
        return result.output.trim()
    }

    @Test
    fun `plusAssign on a mutable list answers what Kotlin answers`() {
        assertEquals(kotlinAnswer(), runProbe(PROBE_SOURCE))
    }

    private fun fill(target: MutableList<Int>) {
        target += 9
    }

    /** The probe's expressions, evaluated by the real stdlib. */
    private fun kotlinAnswer(): String {
        val xs = mutableListOf(1)
        val alias = xs
        xs += 2
        xs -= 1
        fill(xs)
        var ro: List<Int> = listOf(1)
        val kept = ro
        ro = ro + 2
        return "" + xs.size + "|" + alias.size + "|" + alias.joinToString(",") + "|" + ro.size + "|" + kept.size
    }

    private companion object {
        const val PROBE_SOURCE = """
            fun fill(target: MutableList<Int>) {
                target += 9
            }

            fun probe(): String {
                val xs = mutableListOf(1)
                val alias = xs
                xs += 2
                xs -= 1
                fill(xs)
                var ro: List<Int> = listOf(1)
                val kept = ro
                ro = ro + 2
                return "" + xs.size + "|" + alias.size + "|" + alias.joinToString(",") + "|" + ro.size + "|" + kept.size
            }
            """
    }
}
