package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `KClass.simpleName` under JS: a class IS its constructor, so `X::class.simpleName` is `X.name`
 * and `this::class.simpleName` is `this.constructor.name` — the RUNTIME class, subclass included.
 * Unhandled, the latter emitted `this.simpleName`, a read of nothing. EXECUTED under node.
 */
class JsClassSimpleNameTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-class-simplename").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching { ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0 }.getOrDefault(false)
    }

    private fun probe(source: String): String {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script = "\"use strict\";\n" + KtoxJsRuntime.lib + "\n" + js + "\nprocess.stdout.write(String(probe()));\n"
        val file = File(tempDir, "simplename.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "node failed:\n$out\n$script")
        return out.trim()
    }

    @Test
    fun `this and a class literal both answer the runtime class name`() {
        assertEquals(
            "Move/furycutter/furycutter",
            probe(
                """
                open class Move {
                    fun id(): String = this::class.simpleName!!
                }

                class furycutter : Move()

                fun probe(): String = Move().id() + "/" + furycutter().id() + "/" + furycutter::class.simpleName
                """,
            ),
        )
    }
}
