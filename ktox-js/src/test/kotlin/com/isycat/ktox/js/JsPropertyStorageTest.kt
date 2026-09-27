package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A property's storage under its accessors, EXECUTED on V8 for parity with the C++ fix: a bodied setter over a plain
 * getter writes the field the reads see, and a property with a bodied getter starts with its initializer.
 */
class JsPropertyStorageTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-property-storage").toFile()

    // A sequence source needs the sequence runtime, which a panorama page loads as its own script.
    private val sequenceLib: String =
        checkNotNull(javaClass.getResourceAsStream("/ktox_sequence.js")) { "ktox_sequence.js missing" }.bufferedReader().readText()

    private fun probe(source: String): String =
        runCatching {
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
                    listOf("\"use strict\";", "var $ = { Msg: function () {} };", KtoxJsRuntime.all, sequenceLib, js, "console.log(String(probe()));", "").joinToString(System.lineSeparator()),
                )
            if (result.exitCode == 0) result.output.trim() else "!! ${result.output.take(500)}\n--- js:\n$js"
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    @Test
    fun `accessors write and read the storage the class declares`() {
        assertEquals(
            "1|a?|8|10|q!?",
            probe(
                """
                class B {
                    var x: Int = 1
                        set(value) {
                            field = value * 2
                        }
                    var y: String = "a"
                        get() = field + "?"
                        set(value) {
                            field = value + "!"
                        }
                    val z: Int = 7
                        get() = field + 1
                }

                fun probe(): String {
                    val b = B()
                    val first = "" + b.x + "|" + b.y + "|" + b.z
                    b.x = 5
                    b.y = "q"
                    return first + "|" + b.x + "|" + b.y
                }
                """,
            ),
        )
    }

    @Test
    fun `an object's accessors write and read the storage it declares`() {
        assertEquals(
            "1|a?|8|10|q!?",
            probe(
                """
                object Cfg {
                    var x: Int = 1
                        set(value) {
                            field = value * 2
                        }
                    var y: String = "a"
                        get() = field + "?"
                        set(value) {
                            field = value + "!"
                        }
                    val z: Int = 7
                        get() = field + 1
                }

                fun probe(): String {
                    val first = "" + Cfg.x + "|" + Cfg.y + "|" + Cfg.z
                    Cfg.x = 5
                    Cfg.y = "q"
                    return first + "|" + Cfg.x + "|" + Cfg.y
                }
                """,
            ),
        )
    }

    @Test
    fun `a companion's accessors write and read the storage it declares`() {
        assertEquals(
            "1|a?|8|10|q!?",
            probe(
                """
                class Host {
                    companion object {
                        var x: Int = 1
                            set(value) {
                                field = value * 2
                            }
                        var y: String = "a"
                            get() = field + "?"
                            set(value) {
                                field = value + "!"
                            }
                        val z: Int = 7
                            get() = field + 1
                    }
                }

                fun probe(): String {
                    val first = "" + Host.x + "|" + Host.y + "|" + Host.z
                    Host.x = 5
                    Host.y = "q"
                    return first + "|" + Host.x + "|" + Host.y
                }
                """,
            ),
        )
    }
}
