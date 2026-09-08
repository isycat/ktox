package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * THE RULE inside the JS EMITTER: a call the frontend bound to a program declaration keeps that
 * declaration's route through every language-specific rendering — a member named as a
 * `kotlin.math` lowering (`pow`, `roundToInt`) is the member whatever the file imports, a call
 * bound to the standard library's `let`/`also` is the scope function whatever same-named
 * extension the program declares, an extension `operator fun invoke` through a local is the
 * extension's scoped free face, and an override of an interface's operator is the class's
 * `invoke` whether or not the override repeats the keyword.
 */
class JsEmitterCalleeRuleTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-emitter-callee-rule").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(
        source: String,
        fileName: String = "Test.kt",
    ): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        return try {
            val file = File(tempDir, fileName).apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun assertRuns(
        js: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "emitter-callee-rule.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n$js")
    }

    /**
     * A program member named `pow`, `roundToInt` or `roundToLong` is that member beside a
     * `kotlin.math` import: the math lowerings (`Math.pow`, `Math.round`) apply only to a call the
     * frontend bound to the `kotlin.math` declaration. The dot-call renderer keyed them on the
     * file's IMPORT and the callee's NAME, so `v.pow(2)` on a class declaring `pow` emitted
     * `Math.pow(v, 2)` — NaN — the moment the file imported any `kotlin.math` function.
     */
    @Test
    fun `a program member named as a kotlin math lowering is the member beside the import`() {
        val js =
            transpile(
                """
                import kotlin.math.pow
                import kotlin.math.roundToInt
                import kotlin.math.sqrt

                class Vec(val x: Double) {
                    fun pow(n: Int): String = "pow:" + n

                    fun roundToInt(): String = "round"

                    fun roundToLong(): String = "roundL"
                }

                fun probe(): String {
                    val v = Vec(2.0)
                    val maybe: Vec? = Vec(1.0)
                    return v.pow(2) + " " + v.roundToInt() + " " + v.roundToLong() + " " + (maybe?.pow(3) ?: "-") + " " +
                        2.0.pow(3).toInt() + " " + 2.6.roundToInt() + " " + sqrt(9.0).toInt()
                }
                """,
            )
        assertContains(js, "v.pow(2)", message = "the member is called as the member:\n$js")
        assertContains(js, "v.roundToInt()", message = "the member is called as the member:\n$js")
        assertFalse(js.contains("Math.pow(v"), "a program member named `pow` is never the math lowering:\n$js")
        assertFalse(js.contains("Math.round(v"), "a program member named `roundToInt` is never the math lowering:\n$js")
        assertContains(js, "Math.pow(2.0, 3)", message = "the stdlib's own `pow` still lowers:\n$js")
        assertRuns(js, "pow:2 round roundL pow:3 8 3 3")
    }

    /**
     * A call the frontend bound to the standard library's `let` or `also` — the block form, the
     * stdlib's own — is the scope function, whatever same-named extension the program declares on
     * the receiver's type; the extension answers only the call bound to it. The selector renderer
     * claimed every call of the name for the program's extension (`Sub_N_ext_let(s, (it) => …)`),
     * its only guard being that the frontend did not say MEMBER — and a stdlib callee is neither.
     */
    @Test
    fun `a call bound to the standard library's scope function is never claimed by a same-named extension`() {
        val js =
            transpile(
                """
                class Sub(val n: Int) {
                    fun measure(): Int = n
                }

                fun Sub.let(s: String): String = "sub-let:" + s

                class Box(val items: List<Int>) {
                    fun measure(): Int = items.size
                }

                fun Box.also(s: String): String = "box-also:" + s

                fun probe(): String {
                    val s = Sub(1)
                    val b = Box(listOf(1, 2))
                    val viaStdlib = s.let { it.let("x") }
                    val chained = b.also { it.measure() }.measure()
                    return viaStdlib + " " + chained + " " + b.also("t") + " " + s.let("y")
                }
                """,
            )
        assertContains(js, "Sub_N_ext_let(", message = "the extension answers the call bound to it:\n$js")
        assertFalse(js.contains("Sub_N_ext_let(s, ("), "the stdlib's `let { }` is never the extension's:\n$js")
        assertFalse(js.contains("Box_N_ext_also(b, ("), "the stdlib's `also { }` is never the extension's:\n$js")
        assertRuns(js, "sub-let:x 2 box-also:t sub-let:y")
    }

    /**
     * An EXTENSION `operator fun invoke` called through a local is the extension's scoped free
     * face, receiver first, and a member `invoke` is the class's own — the source-shape twin of
     * the lua contract.
     */
    @Test
    fun `an extension invoke through a local is the extension's free face`() {
        val js =
            transpile(
                """
                class Voice2(val n: String)

                operator fun Voice2.invoke(x: Int): String = "voice:" + n + ":" + x

                class Member {
                    operator fun invoke(x: Int): String = "member:" + x
                }

                fun probe(): String {
                    val v = Voice2("a")
                    val m = Member()
                    val f: (Int) -> String = { "fn:" + it }
                    return v(4) + " " + m(5) + " " + f(6)
                }
                """,
            )
        assertContains(js, "Voice2_N_ext_invoke(v, 4)", message = "the call through the local is the extension's face:\n$js")
        assertRuns(js, "voice:a:4 member:5 fn:6")
    }

    /**
     * An override of an interface's `operator fun invoke` written WITHOUT the keyword is an
     * operator by its descriptor: the local's bare call and the interface-typed call are the
     * class's `invoke`.
     */
    @Test
    fun `an override of an interface's operator invoke without the keyword is the class's invoke`() {
        val js =
            transpile(
                """
                interface Handler {
                    operator fun invoke(x: Int): String
                }

                class Hl : Handler {
                    override fun invoke(x: Int): String = "hl:" + x
                }

                fun call(h: Handler): String = h(7)

                fun probe(): String {
                    val hl = Hl()
                    val h: Handler = Hl()
                    return hl(3) + " " + h(4) + " " + call(Hl())
                }
                """,
            )
        assertRuns(js, "hl:3 hl:4 hl:7")
    }
}
