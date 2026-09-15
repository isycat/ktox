package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** Kotlin's `String.plus(Any?)` EXECUTED: the right operand joins as its string, whatever its type. */
class JsStringPlusTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-string-plus").toFile()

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
        val lib = KtoxJsRuntime.all
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "expected $expected:\n${result.output}\n$js")
    }

    @Test
    fun `a string plus any value joins the value's string`() {
        assertProbe(
            """
                fun probe(): String {
                    val n = 3
                    val c = 'x'
                    val d: Int? = null
                    var s = "s"
                    s += 5
                    s += 'y'
                    val parts = listOf("v=" + n, "c=" + c, "a" + "b", "d=" + d, s, "t=" + true)
                    return parts.joinToString("|")
                }
            """,
            "v=3|c=x|ab|d=null|s5y|t=true",
        )
    }
}
