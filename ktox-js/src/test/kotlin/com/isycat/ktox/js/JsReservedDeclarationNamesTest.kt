package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Names Kotlin allows and JS does not, EXECUTED on V8.
 *
 * A top-level `fun delete()`, `fun yield()` or `val new` is a global `function delete()` / `const new`, which strict
 * JS refuses to parse - the whole module failed, loudly. Locals with those names were already renamed by core;
 * top-level functions and properties rename the same way now, and so does every reference to them. A local named
 * like a ktox runtime helper renames too.
 */
class JsReservedDeclarationNamesTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-reserved-declarations").toFile()

    private fun probeFile(source: String): String {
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
                listOf(
                    "\"use strict\";",
                    "var $ = { Msg: function () {} };",
                    KtoxJsRuntime.all,
                    js,
                    "console.log(String(probe()));",
                    "",
                ).joinToString(System.lineSeparator()),
            )
        return if (result.exitCode == 0) result.output.trim() else "!! ${result.output}\n$js"
    }

    @Test
    fun `a top-level declaration keeps a name only another target reserves`() {
        // `repeat` is a lua keyword and `register` a C++ one; JS carries both, and a page's markup calls a module's
        // top-level functions by name, so neither renames here.
        assertEquals(
            "7|8",
            probeFile(
                """
                fun repeat(): Int = 7

                fun register(): Int = 8

                fun probe(): String = "" + repeat() + "|" + register()
                """,
            ),
        )
    }

    @Test
    fun `reserved-word top-level declarations and a ktox-named local load`() {
        assertEquals(
            "7|3|4|5",
            probeFile(
                """
                fun delete(): Int = 7

                fun yield(): Int = 4

                val new: Int = 3

                fun probe(): String {
                    val ktox_tostring = 5
                    return "" + delete() + "|" + new + "|" + yield() + "|" + ktox_tostring
                }
                """,
            ),
        )
    }
}
