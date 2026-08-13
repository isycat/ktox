package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * `super.member(...)` reaches the BASE implementation, EXECUTED under node.
 *
 * Emission cannot tell the two failures apart: a self-call reads exactly like a correct one and then
 * recurses until the stack dies, so the base body actually running is the contract under test.
 */
class JsSuperMemberDispatchTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-super-member").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun assertAnswers(
        source: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val js = transpile(source)
        val script =
            """
            "use strict";
            const assert = require("node:assert/strict");

            $js

            assert.strictEqual(case0(), ${'"'}$expected${'"'});
            """.trimIndent()
        val scriptFile = File(tempDir, "super-check.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "the emitted JS did not reach the base implementation:\n$output\n\n$script")
    }

    @Test
    fun `super call runs the base body and then the override's own`() {
        assertAnswers(
            """
            open class Base {
                var log: String = ""
                open fun onCreated() { log += "base " }
            }

            class Sub : Base() {
                override fun onCreated() {
                    super.onCreated()
                    log += "sub"
                }
            }

            fun case0(): String {
                val s = Sub()
                s.onCreated()
                return s.log
            }
            """,
            "base sub",
        )
    }

    @Test
    fun `super call passes its arguments through in order`() {
        assertAnswers(
            """
            open class Base {
                open fun describe(name: String, level: Int): String = "${'$'}name/${'$'}level"
            }

            class Sub : Base() {
                override fun describe(name: String, level: Int): String = "sub:" + super.describe(name, level + 1)
            }

            fun case0(): String = Sub().describe("axe", 4)
            """,
            "sub:axe/5",
        )
    }

    @Test
    fun `super call reaches a grandparent implementation through the middle class`() {
        assertAnswers(
            """
            open class Root {
                open fun tag(): String = "root"
            }

            open class Middle : Root() {
                override fun tag(): String = "middle(" + super.tag() + ")"
            }

            class Leaf : Middle() {
                override fun tag(): String = "leaf(" + super.tag() + ")"
            }

            fun case0(): String = Leaf().tag()
            """,
            "leaf(middle(root))",
        )
    }

    @Test
    fun `an explicit super qualifier names the type it asks for`() {
        val js =
            transpile(
                """
                interface Named {
                    fun label(): String = "named"
                }

                open class Base {
                    open fun label(): String = "base"
                }

                class Unit : Base(), Named {
                    override fun label(): String = super<Named>.label()
                }
                """,
            )
        assertContains(js, "Named.prototype.label.call(this)")
        assertFalse(js.contains("Base.prototype.label.call(this)"), "the qualifier was ignored:\n$js")
    }

    @Test
    fun `an unqualified super with an interface beside the base means the BASE`() {
        val js =
            transpile(
                """
                interface Marker

                open class Base {
                    open fun label(): String = "base"
                }

                class Unit : Marker, Base() {
                    override fun label(): String = super.label() + "!"
                }
                """,
            )
        assertContains(js, "Base.prototype.label.call(this)")
        assertFalse(js.contains("Marker.prototype.label.call(this)"), "an interface was mistaken for the base:\n$js")
    }

    /** The panorama shape: a classpath base whose members the engine knows by their native names. */
    @Test
    fun `a super call to a @NativeName member uses the NATIVE name the engine knows`() {
        val js =
            transpile(
                """
                import js.ExternPanel

                class Card : ExternPanel() {
                    fun tag() {
                        super.addClass("Badge")
                    }
                }
                """,
            )
        assertContains(js, """ExternPanel.prototype.AddClass.call(this, "Badge")""")
        assertFalse(js.contains("addClass"), "the Kotlin name reached the output:\n$js")
    }

    @Test
    fun `a base PROPERTY read through super is rejected, not answered with a wrong storage`() {
        val failure =
            assertFailsWith<Exception> {
                transpile(
                    """
                    open class Base {
                        open val label: String = "base"
                    }

                    class Sub : Base() {
                        override val label: String get() = super.label + "!"
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "super.label")
    }
}
