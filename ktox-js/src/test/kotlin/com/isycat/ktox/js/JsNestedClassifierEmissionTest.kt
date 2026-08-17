package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Nested classifiers EMIT in JS, as flat siblings of their enclosing construct (pocket2
 * KTOX-ISSUES js entry at 4814).
 *
 * EXECUTED under node, because the two old failure modes were a dead binding (`class Outer {}`
 * emitted, `Nested` nowhere) and — worse — unparseable output (`const Registry = …` between two
 * class methods), which an assertContains test happily passed on.
 */
class JsNestedClassifierEmissionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-nested-emission").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val js = transpile(source)
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "nested-emission.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n$js")
    }

    @Test
    fun `a class-nested class emits and constructs through its flat name`() {
        assertProbe(
            """
                class Outer {
                    class Nested(val x: Int)
                }

                fun probe(): String = "" + Outer.Nested(3).x
            """,
            "3",
        )
    }

    @Test
    fun `a class-nested non-companion object parses and answers`() {
        assertProbe(
            """
                class Holder {
                    object Registry {
                        fun tag(): String = "reg"
                    }
                }

                fun probe(): String = Holder.Registry.tag()
            """,
            "reg",
        )
    }

    @Test
    fun `an object-nested enum parses and its ctor-prop sidecar routes`() {
        assertProbe(
            """
                object Holder {
                    enum class Verdict(val wire: String) {
                        YES("y"),
                        NO("n"),
                    }
                }

                fun probe(): String = Holder.Verdict.YES.wire
            """,
            "y",
        )
    }

    @Test
    fun `an object's own initializer may construct its nested class`() {
        // The guard on placing an object's siblings BEFORE the literal: property initializers run
        // at load, so emitting Row after would read it inside its temporal dead zone.
        assertProbe(
            """
                object Holder {
                    class Row(val v: Int)

                    val first: Int = Row(9).v
                }

                fun probe(): String = "" + Holder.first
            """,
            "9",
        )
    }

    @Test
    fun `an enum-nested class emits on the JS target`() {
        assertProbe(
            """
                enum class Kind {
                    A,
                    B,
                    ;

                    class Tag(val label: String)
                }

                fun probe(): String = Kind.Tag("t").label
            """,
            "t",
        )
    }

    @Test
    fun `a companion still expands into the class as statics`() {
        // Regression guard on the sibling filter: nestedClassifiers() must never claim a companion.
        assertProbe(
            """
                class WithCompanion {
                    companion object {
                        fun make(): Int = 5
                    }
                }

                fun probe(): String = "" + WithCompanion.make()
            """,
            "5",
        )
    }

    @Test
    fun `enum entries are not emitted as classes`() {
        assertProbe(
            """
                enum class Weather(val wire: String) {
                    SUN("sun"),
                    RAIN("rain"),
                }

                fun probe(): String = Weather.SUN.wire
            """,
            "sun",
        )
    }

    @Test
    fun `a companion-nested classifier leaves the class braces`() {
        assertProbe(
            """
                class Outer {
                    companion object {
                        class Helper(val v: Int)

                        fun make(): Int = Helper(5).v
                    }
                }

                fun probe(): String = "" + Outer.make()
            """,
            "5",
        )
    }

    @Test
    fun `a companion constant constructing a nested sibling binds it first`() {
        // `static DEFAULT = new Nested(1)` evaluates at class-definition time, so the sibling must
        // be emitted BEFORE the class — the one exception to the after-the-class default.
        assertProbe(
            """
                class Outer {
                    companion object {
                        val DEFAULT = Nested(1)
                    }

                    class Nested(val v: Int)
                }

                fun probe(): String = "" + Outer.DEFAULT.v
            """,
            "1",
        )
    }

    @Test
    fun `two levels of nesting construct through the innermost name`() {
        assertProbe(
            """
                class A {
                    class B {
                        class C(val v: Int)
                    }
                }

                fun probe(): String = "" + A.B.C(4).v
            """,
            "4",
        )
    }

    @Test
    fun `an inner class is rejected loudly on the JS dispatch too`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    val n = 99

                    class Outer(val n: Int) {
                        inner class In {
                            fun get(): Int = n
                        }

                        fun make(): Int = In().get()
                    }

                    fun probe(): String = "" + Outer(7).make()
                    """,
                )
            }
        assertContains(failure.message ?: "", "INNER")
    }

    @Test
    fun `a value-class nested classifier is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    @JvmInline
                    value class V(val x: Int) {
                        class Nested(val n: Int)
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "value class")
    }

    @Test
    fun `an interface-nested classifier is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    interface Contract {
                        class Impl(val v: Int)
                    }

                    fun probe(): String = "" + Contract.Impl(2).v
                    """,
                )
            }
        assertContains(failure.message ?: "", "interface")
    }
}
