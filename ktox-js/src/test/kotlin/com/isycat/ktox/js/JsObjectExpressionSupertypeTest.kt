package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * An anonymous `object : X { … }` IS an X — `Object.assign(new Base(…), { … })`, carrying the
 * `__ktox_interfaces` list, the materialized interface defaults and the field-backed accessors,
 * exactly as a named `object` is. One with nothing to inherit stays a plain literal (the engine
 * options-bag idiom).
 *
 * EXECUTED, because the broken emission was a well-formed empty literal: `o.twice()` was a
 * TypeError, `o.n` undefined, every `instanceof` false — nothing raised anywhere.
 */
class JsObjectExpressionSupertypeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-object-expression").toFile()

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

    private fun assertProbeAnswers(
        js: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val script =
            "\"use strict\";\n" + js + "\n\n" +
                "const got = probe();\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + JSON.stringify(got)); process.exit(1); }\n"
        val scriptFile = File(tempDir, "object-expression.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n\n$script")
    }

    @Test
    fun `an object expression carries the state and methods of its class supertype`() {
        val js =
            transpile(
                """
                open class Base(val n: Int) {
                    fun twice(): Int = n * 2
                }

                fun probe(): String {
                    val o = object : Base(21) { val extra = 1 }
                    return "" + o.twice() + "/" + o.n + "/" + o.extra
                }
                """,
            )
        assertProbeAnswers(js, "42/21/1")
    }

    @Test
    fun `interface defaults are materialized onto an object expression`() {
        val js =
            transpile(
                """
                interface Greeter {
                    val who: String
                    fun greet(): String = "hi " + who
                }

                fun probe(): String {
                    val g = object : Greeter { override val who: String = "bob" }
                    return g.greet()
                }
                """,
            )
        assertProbeAnswers(js, "hi bob")
    }

    @Test
    fun `interface defaults reach a field-backed abstract property through its accessor`() {
        val js =
            transpile(
                """
                interface Greeter {
                    val who: String
                    fun greet(): String = "hi " + who
                }

                class Named(override val who: String) : Greeter

                fun probe(): String {
                    val g = object : Greeter { override val who: String = "bob" }
                    return g.greet() + "/" + Named("amy").greet()
                }
                """,
            )
        assertProbeAnswers(js, "hi bob/hi amy")
    }

    @Test
    fun `is answers for the extended class and the implemented interface`() {
        val js =
            transpile(
                """
                interface Marker

                open class Base(val n: Int)

                fun probe(): String {
                    val m: Any = object : Marker {}
                    val b: Any = object : Base(1) {}
                    return "${'$'}{m is Marker}/${'$'}{b is Base}/${'$'}{b is Marker}"
                }
                """,
            )
        assertProbeAnswers(js, "true/true/false")
    }

    @Test
    fun `an override reads its own member, an inherited one, and dispatches super`() {
        val js =
            transpile(
                """
                open class Base(val n: Int) {
                    open fun label(): String = "base" + n
                }

                fun probe(): String {
                    val o = object : Base(7) {
                        val tag: String = "t"
                        override fun label(): String = super.label() + "/" + tag + "/" + n
                    }
                    return o.label()
                }
                """,
            )
        assertProbeAnswers(js, "base7/t/7")
    }

    @Test
    fun `an object expression with nothing to inherit stays a plain literal`() {
        val js =
            transpile(
                """
                fun probe(): String {
                    val o = object { val a = 1; val b = 2 }
                    return "" + o.a + o.b
                }
                """,
            )
        assertProbeAnswers(js, "12")
        // The engine options-bag guard: a literal handed to a native call must keep the plain
        // shape — the declared keys and nothing else.
        assertContains(js, "a: 1")
        assertFalse(js.contains("Object.assign"), "the plain-literal branch grew a base:\n$js")
        assertFalse(js.contains("__ktox_interfaces"), "the plain-literal branch grew a membership list:\n$js")
    }

    @Test
    fun `a defaulted parameter on an object-expression member survives`() {
        val js =
            transpile(
                """
                fun probe(): String {
                    val x = object { fun add(a: Int, b: Int = 10): Int = a + b }
                    return "" + x.add(1) + "/" + x.add(1, 2)
                }
                """,
            )
        assertProbeAnswers(js, "11/3")
    }

    @Test
    fun `an init block inside an object expression runs against the object`() {
        val js =
            transpile(
                """
                fun probe(): String {
                    val o = object {
                        var n = 1
                        init { n = n + 41 }
                    }
                    return "" + o.n
                }
                """,
            )
        assertProbeAnswers(js, "42")
    }

    @Test
    fun `named and partial super-constructor arguments bind the declared slots`() {
        val js =
            transpile(
                """
                open class Effect(val wire: String, val turns: Int = 5)

                fun probe(): String {
                    val a = object : Effect(turns = 4, wire = "tailwind") {}
                    val b = object : Effect("reflect") {}
                    return "${'$'}{a.wire}/${'$'}{a.turns}/${'$'}{b.wire}/${'$'}{b.turns}"
                }
                """,
            )
        assertProbeAnswers(js, "tailwind/4/reflect/5")
    }

    @Test
    fun `a generic supertype strips its type arguments from the constructor call`() {
        val js =
            transpile(
                """
                open class Box<T>(val v: T)

                fun probe(): String {
                    val o = object : Box<Int>(1) {}
                    return "" + o.v
                }
                """,
            )
        assertProbeAnswers(js, "1")
        assertContains(js, "new Box(1)")
    }

    @Test
    fun `an exception supertype maps to the platform Error`() {
        val js =
            transpile(
                """
                fun probe(): String {
                    val e: Any = object : Exception("boom") {}
                    return "ok"
                }
                """,
            )
        // Bare V8 has no global `Exception` — the emitted constructor must be the platform Error.
        assertContains(js, "new Error(")
        assertProbeAnswers(js, "ok")
    }

    @Test
    fun `an accessor-bodied property member is rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    interface Greeter {
                        val who: String
                        fun greet(): String = "hi " + who
                    }

                    fun probe(): String {
                        val g = object : Greeter { override val who: String get() = "bob" }
                        return g.greet()
                    }
                    """,
                )
            }
        assertContains(ex.message.orEmpty(), "who")
    }

    @Test
    fun `a member body capturing an enclosing member is rejected loudly`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    interface Ticker { fun tick() }

                    class Holder {
                        var count = 0

                        fun listener(): Ticker =
                            object : Ticker {
                                override fun tick() {
                                    count = count + 1
                                }
                            }
                    }

                    fun probe(): String = "" + Holder().listener()
                    """,
                )
            }
        assertContains(ex.message.orEmpty(), "count")
    }
}
