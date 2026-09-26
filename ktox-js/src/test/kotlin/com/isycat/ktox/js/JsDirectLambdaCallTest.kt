package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A lambda called where it is written, EXECUTED on V8: `{ x: Int -> x + 1 }(3)` and `C::f.invoke(c, 3)` (the
 * reference becomes a lambda) were written `(x) => { ... }(3)`, a SyntaxError - an arrow function is called only in
 * parentheses. Core parenthesizes the bare form once for every target; the parenthesized spellings, a bound reference
 * and a held reference already ran. Every expected value is what the same Kotlin answers here.
 */
class JsDirectLambdaCallTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-direct-lambda-call").toFile()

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
                    listOf("\"use strict\";", "var $ = { Msg: function () {} };", KtoxJsRuntime.all, js, "console.log(String(probe()));", "").joinToString(System.lineSeparator()),
                )
            if (result.exitCode == 0) result.output.trim() else "!! ${result.output.take(500)}\n--- js:\n$js"
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    private class C(val base: Int = 10) {
        fun f(n: Int): Int = base + n
    }

    private fun expected(): String {
        val direct = { x: Int -> x + 1 }(3)
        val wrapped = ({ x: Int -> x * 2 })(4)
        val unbound = (C::f)(C(), 3)
        val invoked = C::f.invoke(C(20), 4)
        val c = C(30)
        val bound = (c::f)(5)
        val held: (C, Int) -> Int = C::f
        val viaHeld = held(C(40), 6)
        return "$direct|$wrapped|$unbound|$invoked|$bound|$viaHeld"
    }

    @Test
    fun `a lambda and a reference called where they are written`() {
        assertEquals(
            expected(),
            probe(
                """
                class C(val base: Int = 10) {
                    fun f(n: Int): Int = base + n
                }

                fun probe(): String {
                    val direct = { x: Int -> x + 1 }(3)
                    val wrapped = ({ x: Int -> x * 2 })(4)
                    val unbound = (C::f)(C(), 3)
                    val invoked = C::f.invoke(C(20), 4)
                    val c = C(30)
                    val bound = (c::f)(5)
                    val held: (C, Int) -> Int = C::f
                    val viaHeld = held(C(40), 6)
                    return "${'$'}{direct}|${'$'}{wrapped}|${'$'}{unbound}|${'$'}{invoked}|${'$'}{bound}|${'$'}{viaHeld}"
                }
                """,
            ),
        )
    }
}
