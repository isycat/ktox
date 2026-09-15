package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `?.invoke` on a nullable function value EXECUTED on V8: as a statement, as the body of a braceless `if`, and as a
 * value. The Lua twin rendered the `if` body as a value where a statement belongs.
 */
class JsNullableFunctionInvokeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-nullable-invoke").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script = "\"use strict\";\n" + KtoxJsRuntime.all + "\n" + js + "\nconsole.log(String(probe()));\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "V8 failed:\n${result.output}\n\n$js")
        assertEquals(expected, result.output.trim(), "probe() on V8:\n$js")
    }

    @Test
    fun `a nullable function value invoked safely runs only when it is there`() {
        assertProbe(
            """
            class Dialog {
                var raiseSignal: ((String) -> Unit)? = null
                var onShow: (() -> Unit)? = null
                var log: String = ""

                fun signal(sig: String) {
                    if (sig != "") raiseSignal?.invoke(sig)
                }

                fun either(sig: String) {
                    if (sig == "") onShow?.invoke() else raiseSignal?.invoke(sig)
                }

                fun relay(signals: List<String>) {
                    for (s in signals) raiseSignal?.invoke(s)
                }

                fun pick(n: Int) {
                    when (n) {
                        1 -> onShow?.invoke()
                        else -> raiseSignal?.invoke("n" + n)
                    }
                }

                fun show() {
                    onShow?.invoke()
                }
            }

            fun probe(): String {
                val d = Dialog()
                d.signal("early")
                d.either("")
                d.relay(listOf("x"))
                d.pick(1)
                d.show()
                d.raiseSignal = { d.log += "[" + it + "]" }
                d.onShow = { d.log += "shown" }
                d.signal("go")
                d.signal("")
                d.either("")
                d.either("e")
                d.relay(listOf("r1", "r2"))
                d.pick(1)
                d.pick(2)
                d.show()
                val add: ((Int, Int) -> Int)? = { a, b -> a + b }
                val none: ((Int, Int) -> Int)? = null
                return d.log + "|" + (add?.invoke(2, 3) ?: -1) + "|" + (none?.invoke(2, 3) ?: -1)
            }
            """,
            "[go]shown[e][r1][r2]shown[n2]shown|5|-1",
        )
    }
}
