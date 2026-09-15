package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A derived class calls `super()` before it touches `this`.
 *
 * EXECUTED, because JS enforces it at RUNTIME: the emitted `super()` was keyed on the call having
 * arguments, so `class Sub : Base()` compiled fine and then threw on every construction.
 */
class JsDerivedConstructorTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-derived-ctor").toFile()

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
        assertEquals(0, result.exitCode, "expected $expected:\n${result.output}")
    }

    @Test
    fun `a no-argument super call still runs`() {
        assertProbe(
            """
                open class Base {
                    val tag: String = "base"
                }

                class Sub(val extra: String) : Base()

                fun probe(): String = Sub("x").tag + "/" + Sub("x").extra
            """,
            "base/x",
        )
    }
}
