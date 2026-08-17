package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Interface DEFAULT members materialize on their implementors (pocket2 KTOX-ISSUES js entries at
 * 4817 and 4970).
 *
 * EXECUTED, because the failure was a TypeError at the first call: an interface emits nothing in
 * JS, so a class or object that took a default had no member at all, and a `by`-delegation
 * forwarder crashed one call deeper on the delegate.
 */
class JsInterfaceDefaultsTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-interface-defaults").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpileAll(vararg sources: Pair<String, String>): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        return try {
            val files = sources.map { (name, text) -> File(tempDir, name).apply { writeText(text.trimIndent()) } }
            files.joinToString("\n") { transpiler.transpile(it, allSourceFiles = files) }
        } finally {
            transpiler.close()
        }
    }

    private fun runProbe(
        js: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val lib = KtoxJsRuntime.all
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "interface-defaults.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ) = runProbe(transpileAll("Test.kt" to source), expected)

    @Test
    fun `a default method reaches an implementor that overrides nothing`() {
        assertProbe(
            """
                interface Greeter {
                    val who: String

                    fun greet(): String = "hi " + who
                }

                class Impl(override val who: String) : Greeter

                fun probe(): String = Impl("x").greet()
            """,
            "hi x",
        )
    }

    @Test
    fun `an explicit override wins over the default`() {
        assertProbe(
            """
                interface Greeter {
                    fun greet(): String = "default"
                }

                class Loud : Greeter {
                    override fun greet(): String = "LOUD"
                }

                fun probe(): String = Loud().greet()
            """,
            "LOUD",
        )
    }

    @Test
    fun `a default getter answers through the interface and a field override answers itself`() {
        assertProbe(
            """
                interface Tagged {
                    val tag: String get() = "d"
                }

                class Plain : Tagged

                class Named : Tagged {
                    override val tag: String = "n"
                }

                fun probe(): String {
                    val a: Tagged = Plain()
                    val b: Tagged = Named()
                    return a.tag + "/" + b.tag
                }
            """,
            "d/n",
        )
    }

    @Test
    fun `a constructor override val counts as provided`() {
        assertProbe(
            """
                interface Labeled {
                    val label: String get() = "d"
                }

                class Impl(override val label: String) : Labeled

                fun probe(): String {
                    val x: Labeled = Impl("own")
                    return x.label
                }
            """,
            "own",
        )
    }

    @Test
    fun `an object declaration carries the defaults too`() {
        assertProbe(
            """
                interface Greeter {
                    fun greet(): String = "hi"
                }

                object Only : Greeter

                fun probe(): String = Only.greet()
            """,
            "hi",
        )
    }

    @Test
    fun `a default whose body reads an interface member answers on an object`() {
        assertProbe(
            """
                interface Greeter {
                    val who: String

                    fun greet(): String = "hi " + who
                }

                object Only : Greeter {
                    override val who: String = "o"
                }

                fun probe(): String = Only.greet()
            """,
            "hi o",
        )
    }

    @Test
    fun `a by-delegation forwarder reaches a default on the delegate`() {
        assertProbe(
            """
                interface Defaulted {
                    fun hello(): String = "default"
                }

                class Plain : Defaulted

                class DefaultWrap(d: Defaulted) : Defaulted by d

                fun probe(): String = DefaultWrap(Plain()).hello() + "/" + Plain().hello()
            """,
            "default/default",
        )
    }

    @Test
    fun `a default getter property reads through a by-delegating class`() {
        assertProbe(
            """
                interface Tagged {
                    val tag: String get() = "d"
                }

                class Plain : Tagged

                class Wrap(d: Tagged) : Tagged by d

                fun probe(): String {
                    val w: Tagged = Wrap(Plain())
                    return w.tag
                }
            """,
            "d",
        )
    }

    @Test
    fun `a data class keeps its synthesized toString over an interface default`() {
        assertProbe(
            """
                interface Described {
                    override fun toString(): String = "iface"
                }

                data class Row(val a: Int) : Described

                fun probe(): String = Row(1).toString()
            """,
            "Row(a=1)",
        )
    }

    @Test
    fun `a by-delegating wrapper does not get an Any member materialized`() {
        // Kotlin gives the wrapper Any.toString (delegatedMembersOf deliberately forwards no Any
        // member), so materializing the interface's invalid-Kotlin default would be silent wrong
        // output on the wrapper.
        val js =
            transpileAll(
                "Test.kt" to
                    """
                    interface Described {
                        override fun toString(): String = "iface"
                    }

                    class Inner : Described

                    class Wrap(d: Described) : Described by d

                    fun probe(): String = (Wrap(Inner()).toString() == "iface").toString()
                    """,
            )
        assertFalse(
            js.contains("return \"iface\""),
            "an Any member must never materialize:\n$js",
        )
        runProbe(js, "false")
    }

    @Test
    fun `a default inherited through a superclass still answers on the subclass`() {
        assertProbe(
            """
                interface Greeter {
                    fun greet(): String = "hi"
                }

                open class Base : Greeter

                class Sub : Base()

                fun probe(): String = Sub().greet()
            """,
            "hi",
        )
    }

    @Test
    fun `a default whose body calls another default of the same interface`() {
        assertProbe(
            """
                interface Chain {
                    fun inner(): String = "a"

                    fun outer(): String = inner() + "b"
                }

                class Takes : Chain

                class Overrides : Chain {
                    override fun inner(): String = "X"
                }

                fun probe(): String = Takes().outer() + "/" + Overrides().outer()
            """,
            "ab/Xb",
        )
    }

    @Test
    fun `the interface and the implementor may live in separate files`() {
        runProbe(
            transpileAll(
                "Greeter.kt" to
                    """
                    interface Greeter {
                        val who: String

                        fun greet(): String = "hi " + who
                    }
                    """,
                "Impl.kt" to
                    """
                    class Impl(override val who: String) : Greeter

                    fun probe(): String = Impl("x").greet()
                    """,
            ),
            "hi x",
        )
    }

    @Test
    fun `an object with a field-backed abstract property answers the accessor`() {
        assertProbe(
            """
                interface HasName {
                    val name: String
                }

                object O : HasName {
                    override val name: String = "x"
                }

                fun probe(): String {
                    val h: HasName = O
                    return h.name
                }
            """,
            "x",
        )
    }
}
