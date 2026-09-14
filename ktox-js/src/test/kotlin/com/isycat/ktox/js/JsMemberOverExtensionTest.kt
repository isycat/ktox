package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * A MEMBER beats a same-named extension. On `DotaUnit : EngineUnit, PureUnit`, Kotlin resolves
 * `this.dota.health` to EngineUnit's `health` and `this.dota.removeSelf()` to EngineUnit's
 * `removeSelf`, never to the `PureUnit` extensions of the same names they sit in.
 *
 * EXECUTED, because the wrong answer runs: resolved to the extension, the getter called itself until
 * the stack ran out, and the write stored a field the engine never reads.
 */
class JsMemberOverExtensionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-member-over-extension").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    @Test
    fun `a member wins over a same-named extension on a source interface extending an extern`() {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            import js.EngineUnit

                            interface PureUnit

                            interface DotaUnit :
                                EngineUnit,
                                PureUnit

                            val PureUnit.dota: DotaUnit get() = this as DotaUnit

                            val PureUnit.health: Int get() = this.dota.health

                            fun PureUnit.heal(amount: Int) {
                                this.dota.health = this.dota.health + amount
                            }

                            fun PureUnit.removeSelf() {
                                this.dota.removeSelf()
                            }

                            fun probe(unit: PureUnit): String {
                                unit.heal(3)
                                unit.removeSelf()
                                return "" + unit.health
                            }
                            """.trimIndent(),
                        )
                    }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        for (face in listOf(".GetHealth()", ".SetHealth(", ".RemoveSelf()")) {
            assertContains(js, face, message = "the member's engine method `$face`:\n$js")
        }
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "const handle = { hp: 4, GetHealth() { return this.hp; }, SetHealth(v) { this.hp = v; }, RemoveSelf() { this.hp += 100; } };\n" +
                "const got = String(probe(handle));\n" +
                "if (got !== \"107\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "member-over-extension.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected 107:\n$output\n$js")
    }
}
