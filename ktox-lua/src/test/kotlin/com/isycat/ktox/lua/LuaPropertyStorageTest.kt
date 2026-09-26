package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * A property's storage under its accessors, EXECUTED under LuaJ for parity with the C++ fix: a bodied setter over a
 * plain getter writes the field the reads see, and a property with a bodied getter starts with its initializer.
 */
class LuaPropertyStorageTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-property-storage").toFile()

    private fun probe(source: String): String =
        runCatching {
            val transpiler = KotlinToLuaTranspiler()
            val lua =
                try {
                    val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                    transpiler.transpile(file, allSourceFiles = listOf(file))
                } finally {
                    transpiler.close()
                }
            val globals = JsePlatform.standardGlobals()
            globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
            runCatching {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, "Test.lua").call()
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message}\n$lua" }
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
