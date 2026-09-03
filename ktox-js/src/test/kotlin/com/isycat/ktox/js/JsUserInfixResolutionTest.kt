package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A named infix is a CALL to whatever the frontend bound it to — a member, an extension (on
 * whichever receiver, whichever overload), or a stdlib operator — and the emitted call names the
 * same function the declaration emitted. Executed under node, because the failures these guard
 * were silent at transpile time: `||` answering the left operand, a user infix shipped verbatim
 * (a SyntaxError), core's free-face spelling of a name this emitter scopes differently, a lambda
 * whose receiver was never bound.
 */
class JsUserInfixResolutionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-user-infix").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun assertProbe(
        source: String,
        expected: String,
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
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "user-infix.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n$js")
    }

    @Test
    fun `a member named like an operator is the member, and the operators stay operators`() {
        assertProbe(
            """
            class Row(val text: String) {
                infix fun or(other: Row): Row = Row(text + "|" + other.text)

                infix fun then(other: Row): Row = Row(text + ">" + other.text)
            }

            fun probe(): String {
                val a = Row("a")
                val b = Row("b")
                val flags = true or false
                val bits = 1 or 2
                return "" + flags + " " + bits + " " + (a or b).text + " " + (a then b).text + " " + a.or(b).text
            }
            """,
            "true 3 a|b a>b a|b",
        )
    }

    @Test
    fun `an extension named like an operator is the extension where the frontend binds it`() {
        assertProbe(
            """
            infix fun Any.or(other: Any): String = "P(" + this + "," + other + ")"

            fun probe(): String {
                val flags = true or false
                return "" + flags + " " + ("p" or "q")
            }
            """,
            "true P(p,q)",
        )
    }

    @Test
    fun `same-named extensions on different receivers route by the receiver`() {
        assertProbe(
            """
            class Speaker(val name: String)

            infix fun Speaker.says(line: String): String = name + ": " + line

            infix fun String.says(line: String): String = this + " says " + line

            fun probe(): String {
                val s = Speaker("io")
                return (s says "hi") + " " + ("bob" says "yo") + " " + s.says("dot") + " " + "bob".says("dotted")
            }
            """,
            "io: hi bob says yo io: dot bob says dotted",
        )
    }

    @Test
    fun `overloads on one receiver are told apart by a function-type parameter`() {
        assertProbe(
            """
            class Speaker(val name: String)

            infix fun Speaker.says(line: String): String = name + ": " + line

            infix fun Speaker.says(line: () -> String): String = name + "~ " + line()

            fun probe(): String {
                val s = Speaker("io")
                return (s says "hi") + " " + (s says { "later" }) + " " + s.says("dot") + " " + s.says { "dotlater" }
            }
            """,
            "io: hi io~ later io: dot io~ dotlater",
        )
    }

    @Test
    fun `a receiver lambda binds its receiver, however the caller invokes it`() {
        assertProbe(
            """
            class Speaker(val name: String)

            infix fun Speaker.says(line: String): String = name + ": " + line

            class Scope {
                val items = mutableListOf<String>()
                val speaker = Speaker("io")

                fun add(s: String) {
                    items.add(s)
                }
            }

            fun build(script: Scope.() -> Unit): Scope {
                val s = Scope()
                s.script()
                return s
            }

            fun buildToo(script: Scope.() -> Unit): Scope {
                val s = Scope()
                script(s)
                return s
            }

            fun probe(): String {
                val built =
                    build {
                        add("one")
                        add(speaker says "two")
                        this.add("three")
                        items.add("four")
                    }
                val again = buildToo { add("five") }
                return built.items.joinToString(",") + " " + again.items.joinToString(",")
            }
            """,
            "one,io: two,three,four five",
        )
    }
}
