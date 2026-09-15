package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `@ReplaceReferencesWithLiteral` EXECUTED on V8 with its value spelled as a `const val`, a template of one, or a
 * literal with escapes, which is all an annotation argument may be. Only the argument's first literal piece was read:
 * a constant answered nothing, so no reference was replaced and each one threw a ReferenceError (roshandatingsim's
 * `@ReplaceReferencesWithLiteral(QUESTKIT_CLIENT_READY)` event key), and an escape cut the value short.
 */
class JsReplaceReferencesConstTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-replace-references-const").toFile()

    @Test
    fun `a replaced reference answers the constant its annotation names`() {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val files =
                    listOf(
                        File(tempDir, "Events.kt").apply {
                            writeText(
                                """
                                package quest

                                const val CLIENT_READY = "questkit_client_ready"
                                """.trimIndent(),
                            )
                        },
                        File(tempDir, "Keys.kt").apply {
                            writeText(
                                """
                                package shared

                                import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
                                import com.isycat.ktox.annotations.externalSource
                                import quest.CLIENT_READY

                                @ReplaceReferencesWithLiteral(CLIENT_READY)
                                val READY: String = externalSource()

                                @ReplaceReferencesWithLiteral("${'$'}{CLIENT_READY}_ack")
                                val ACK: String = externalSource()

                                @ReplaceReferencesWithLiteral("say \"hi\"")
                                val QUOTED: String = externalSource()

                                fun probe(): String = READY + "|" + READY.length + "|" + ACK + "|" + QUOTED
                                """.trimIndent(),
                            )
                        },
                    )
                files.joinToString("\n") { transpiler.transpile(it, allSourceFiles = files) }
            } finally {
                transpiler.close()
            }
        val script = "\"use strict\";\n" + KtoxJsRuntime.all + "\n" + js + "\nconsole.log(String(probe()));\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n\n$js")
        assertEquals(
            "questkit_client_ready|21|questkit_client_ready_ack|say \"hi\"",
            result.output.trim(),
            "probe() on V8:\n$js",
        )
    }
}
