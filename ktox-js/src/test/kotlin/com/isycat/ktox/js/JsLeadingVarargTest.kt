package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A vararg that is not the last parameter: Kotlin fills it positionally and reaches what follows
 * by name. JS allows a rest parameter only last, so the elements arrive packed as one array.
 * Executed under node.
 */
class JsLeadingVarargTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-leading-vararg").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    @Test
    fun `a leading vararg arrives packed, a trailing one stays the rest parameter`() {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val source =
            """
            fun tag(vararg xs: Int, sep: String = ",", wrap: (String) -> String): String {
                val parts = mutableListOf<String>()
                for (x in xs) parts.add(x.toString())
                return wrap(parts.joinToString(sep))
            }

            class Picker {
                fun chooses(vararg options: String, tail: String): String {
                    var joined = ""
                    for (option in options) joined += option + "|"
                    return joined + tail + options.size
                }
            }

            fun sum(vararg xs: Int): Int {
                var s = 0
                for (x in xs) s += x
                return s
            }

            fun probe(): String =
                tag(1, 2, sep = ";") { "[" + it + "]" } + " " + tag(3) { it } + " " + tag { "(" + it + ")" } + " " +
                    Picker().chooses("a", "b", tail = "!") + " " + sum(4, 5)
            """
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val expected = "[1;2] 3 () a|b|!2 9"
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "leading-vararg.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n$js")
    }
}
