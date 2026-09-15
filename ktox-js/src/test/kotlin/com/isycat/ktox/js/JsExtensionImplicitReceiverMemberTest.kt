package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A builtin receiver's members named without `this` inside an extension EXECUTED on V8. The Lua twin emitted `size`
 * in `fun <T> List<T>.lastItem(): T = this[size - 1]` as a bare global.
 */
class JsExtensionImplicitReceiverMemberTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-extension-implicit-member").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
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
    }

    @Test
    fun `an extension reads its builtin receiver's members without naming it`() {
        assertProbe(
            """
            fun <T> List<T>.lastItem(): T = this[size - 1]

            fun String.shout(): String = uppercase() + length

            fun <K, V> Map<K, V>.sizeLabel(): String = "n=" + size + (if (isEmpty()) "!" else "")

            fun probe(): String =
                listOf(1, 2, 3).lastItem().toString() + "|" + "ab".shout() + "|" + mapOf(1 to 2).sizeLabel() + "|" +
                    listOf(4, 5).run { size } + "|" + with("xyz") { length }
            """,
            "3|AB2|n=1|2|3",
        )
    }
}
