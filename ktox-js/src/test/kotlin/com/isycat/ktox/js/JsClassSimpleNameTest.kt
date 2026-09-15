package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `KClass.simpleName` under JS: a class IS its constructor, so `X::class.simpleName` is `X.name`
 * and `this::class.simpleName` is `this.constructor.name` — the RUNTIME class, subclass included.
 * Unhandled, the latter emitted `this.simpleName`, a read of nothing. EXECUTED on V8.
 */
class JsClassSimpleNameTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-class-simplename").toFile()

    private fun probe(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script = "\"use strict\";\n" + KtoxJsRuntime.lib + "\n" + js + "\nprocess.stdout.write(String(probe()));\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n$script")
        return result.output.trim()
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
