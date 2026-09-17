package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `this` inside a value-position `when` or `if` in an EXTENSION function, EXECUTED on V8.
 *
 * An extension's receiver is its first parameter, `self`, and `this` in its body means that parameter. A `when` used as
 * a value is emitted as an arrow function called in place, and the expression transpiler written inside it did not
 * carry the receiver: `when (this)` compared the arrow's lexical `this` (undefined in a strict-mode function) and threw
 * NoWhenBranchMatched for every entry.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class JsExtensionThisValueTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-extension-this").toFile()

    private enum class Mode { A, B }

    private fun Mode.describe(): String {
        val k =
            when (this) {
                Mode.A -> "a"
                Mode.B -> "b"
            }
        return k + "!"
    }

    private open class Shape

    private class Box(
        val side: Int,
    ) : Shape()

    private fun Shape.area(): Int =
        when (this) {
            is Box -> side * side
            else -> 0
        }

    private fun Mode.flag(): String {
        val f = if (this == Mode.A) "first" else "second"
        return f
    }

    private fun runProbe(source: String): String {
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
                listOf(
                    "\"use strict\";",
                    "var $ = { Msg: function () {} };",
                    KtoxJsRuntime.all,
                    js,
                    "console.log(String(probe()));",
                    "",
                ).joinToString(System.lineSeparator()),
            )
        return if (result.exitCode == 0) result.output.trim() else "!! ${result.output} // $js"
    }

    @Test
    fun `a when on this in an enum extension`() {
        assertEquals(
            Mode.A.describe() + "," + Mode.B.describe(),
            runProbe(
                """
                enum class Mode { A, B }

                fun Mode.describe(): String {
                    val k =
                        when (this) {
                            Mode.A -> "a"
                            Mode.B -> "b"
                        }
                    return k + "!"
                }

                fun probe(): String = Mode.A.describe() + "," + Mode.B.describe()
                """,
            ),
        )
    }

    @Test
    fun `a when on this in a class extension's expression body`() {
        assertEquals(
            "" + Box(3).area() + "," + Shape().area(),
            runProbe(
                """
                open class Shape

                class Box(val side: Int) : Shape()

                fun Shape.area(): Int =
                    when (this) {
                        is Box -> side * side
                        else -> 0
                    }

                fun probe(): String = "" + Box(3).area() + "," + Shape().area()
                """,
            ),
        )
    }

    @Test
    fun `an if on this in an enum extension`() {
        assertEquals(
            Mode.A.flag() + "," + Mode.B.flag(),
            runProbe(
                """
                enum class Mode { A, B }

                fun Mode.flag(): String {
                    val f = if (this == Mode.A) "first" else "second"
                    return f
                }

                fun probe(): String = Mode.A.flag() + "," + Mode.B.flag()
                """,
            ),
        )
    }
}
