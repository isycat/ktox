package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `==` calls `equals(other: Any?)`, the override every class inherits, and nothing else, EXECUTED on V8. A member
 * `fun equals(other: Word)` is an overload that only an explicit `a.equals(b)` reaches. Core counted any member named
 * `equals` as structural equality, so it emitted a structural comparer for such a class and routed its `==` sites
 * through it: a comparer whose plain-object walk answers `true` for two records with equal fields, where Kotlin compares
 * identity.
 */
class JsEqualsOverloadTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-equals-overload").toFile()

    /** Runs `probe()` and answers the emitted JS. */
    private fun assertProbe(
        source: String,
        expected: String,
    ): String {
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
        assertEquals(expected, result.output.trim(), "probe() on V8:\n$js")
        return js
    }

    @Test
    fun `an equals overload is not the equals that == calls`() {
        val js = assertProbe(EQUALS_OVERLOAD_SOURCE, "false,true,true,false|true,true")
        assertFalse("Word.__ktox_eq" in js, "a class that only overloads equals compares by identity:\n$js")
        assertTrue("Tag.__ktox_eq" in js, "a class that overrides equals keeps its structural comparer:\n$js")
    }

    private companion object {
        const val EQUALS_OVERLOAD_SOURCE = """
            class Word(val s: String) {
                fun equals(other: Word): Boolean = other.s == s
            }

            class Tag(val s: String) {
                override fun equals(other: Any?): Boolean = other is Tag && other.s == s
            }

            fun probe(): String {
                val a = Word("hi")
                val b = Word("hi")
                val words = listOf(a)
                val tags = listOf(Tag("x"))
                return "" + (a == b) + "," + (a != b) + "," + a.equals(b) + "," + words.contains(b) +
                    "|" + (Tag("x") == Tag("x")) + "," + tags.contains(Tag("x"))
            }
            """
    }
}
