package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A call to an overloaded MEMBER reaches the overload the frontend bound it to, whatever the
 * spelling (dotted or infix) and whatever the declaration order: an explicit `@NativeName` on one
 * overload names that overload alone, and unannotated overloads emit and route under distinct
 * parameter-typed names, a vararg form apart from a single one. Executed under node, because the
 * misroute was silent at transpile time: every call site spelled the vararg sibling's name.
 */
class JsMemberOverloadRoutingTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-member-overload-routing").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun assertProbe(
        source: String,
        expected: String,
        entry: String = "probe",
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "const got = String($entry());\n" +
                "if (got !== \"$expected\") { console.log(\"$entry() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "member-overload-routing.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n$js")
    }

    private val expectedRouting = "vararg,text,row,row,vararg | vararg:2;text:hi;row:a;row:a;vararg:0"

    private val probeBody =
        """
        fun probe(): String {
            val v = Voice()
            val a = Choice("a")
            val b = Choice("b")
            val r1 = v.chooses(a, b)
            val r2 = v chooses "hi"
            val r3 = v chooses a
            val r4 = v.chooses(a)
            val r5 = v.chooses()
            return r1 + "," + r2 + "," + r3 + "," + r4 + "," + r5 + " | " + v.log.joinToString(";")
        }
        """.trimIndent()

    @Test
    fun `NativeName overloads beside a vararg sibling each answer their own calls`() {
        assertProbe(
            """
            import com.isycat.ktox.annotations.NativeName

            class Choice(val text: String)

            class Voice {
                val log = mutableListOf<String>()

                fun chooses(vararg choices: Choice): String {
                    log.add("vararg:" + choices.size)
                    return "vararg"
                }

                @NativeName("chooses_text")
                infix fun chooses(text: String): String {
                    log.add("text:" + text)
                    return "text"
                }

                @NativeName("chooses_row")
                infix fun chooses(choice: Choice): String {
                    log.add("row:" + choice.text)
                    return "row"
                }
            }

            $probeBody
            """,
            expectedRouting,
        )
    }

    @Test
    fun `the vararg overload declared last still answers only the vararg calls`() {
        assertProbe(
            """
            import com.isycat.ktox.annotations.NativeName

            class Choice(val text: String)

            class Voice {
                val log = mutableListOf<String>()

                @NativeName("chooses_text")
                infix fun chooses(text: String): String {
                    log.add("text:" + text)
                    return "text"
                }

                @NativeName("chooses_row")
                infix fun chooses(choice: Choice): String {
                    log.add("row:" + choice.text)
                    return "row"
                }

                fun chooses(vararg choices: Choice): String {
                    log.add("vararg:" + choices.size)
                    return "vararg"
                }
            }

            $probeBody
            """,
            expectedRouting,
        )
    }

    @Test
    fun `unannotated member overloads emit distinct names and route by the frontend`() {
        assertProbe(
            """
            class Choice(val text: String)

            class Voice {
                val log = mutableListOf<String>()

                fun chooses(vararg choices: Choice): String {
                    log.add("vararg:" + choices.size)
                    return "vararg"
                }

                infix fun chooses(text: String): String {
                    log.add("text:" + text)
                    return "text"
                }

                infix fun chooses(choice: Choice): String {
                    log.add("row:" + choice.text)
                    return "row"
                }
            }

            $probeBody
            """,
            expectedRouting,
        )
    }

    @Test
    fun `an override of one overload dispatches through the base's name for it`() {
        assertProbe(
            """
            open class Base {
                open fun f(x: Int): String = "base-int:" + x

                fun f(text: String): String = "base-text:" + text
            }

            class Sub : Base() {
                override fun f(x: Int): String = "sub-int:" + x
            }

            fun probe(): String {
                val base = Base()
                val sub = Sub()
                val asBase: Base = Sub()
                return base.f(1) + " " + base.f("x") + " " + sub.f(2) + " " + sub.f("y") + " " +
                    asBase.f(3) + " " + asBase.f("z")
            }
            """,
            "base-int:1 base-text:x sub-int:2 base-text:y sub-int:3 base-text:z",
        )
    }

    @Test
    fun `receiver-subtype extensions route by the static receiver type`() {
        assertProbe(
            """
            open class Step {
                var stepMark = ""
            }

            class Row : Step() {
                var rowMark = ""
            }

            infix fun Step.showWhen(c: () -> Boolean): Step {
                stepMark = "step"
                return this
            }

            infix fun Row.showWhen(c: () -> Boolean): Row {
                rowMark = "row"
                return this
            }

            fun probe2(): String {
                val row = Row()
                row showWhen { true }
                val asStep: Step = Row()
                asStep showWhen { true }
                val chained = (Row() showWhen { true }) showWhen { false }
                return row.rowMark + "/" + row.stepMark + " " + asStep.stepMark + "/" + (asStep as Row).rowMark + " " + chained.rowMark
            }
            """,
            "row/ step/ row",
            entry = "probe2",
        )
    }
}
