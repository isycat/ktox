package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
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

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val lib =
            KotlinToJsTranspiler::class.java.classLoader
                .getResourceAsStream("ktox_panorama.js")
                ?.readBytes()
                ?.decodeToString()
                ?: File("../ktox-panorama/src/main/resources/ktox_panorama.js").readText()
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "derived-ctor.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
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
