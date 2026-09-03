package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A receiver-binding block (`apply { }`, a `T.() -> R` lambda) binds ITS receiver without
 * taking the enclosing one away. Executed under node: a bare write to the block receiver's
 * field shipped unqualified — a ReferenceError in strict mode — and the class's own members
 * must stay reachable from inside the block.
 */
class JsScopeReceiverBindingTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-scope-receiver").toFile()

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
        val file = File(tempDir, "scope-receiver.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n$js")
    }

    @Test
    fun `a bare write inside apply lands on the block's receiver`() {
        assertProbe(
            """
            class Box {
                var label = ""
            }

            fun top(): String {
                val a = Box().apply { label = "a" }
                val b = Box()
                b.apply { label = label + "b" }
                return a.label + b.label
            }

            class Owner {
                fun run(): String {
                    val c = Box().apply { label = "c" }
                    val d = Box()
                    d.apply { label = label + "d" }
                    return c.label + d.label
                }
            }

            fun probe(): String = top() + " " + Owner().run()
            """,
            "ab cd",
        )
    }

    @Test
    fun `a block inside an instance method keeps the class's own members reachable`() {
        assertProbe(
            """
            class Box {
                var label = ""

                fun tag(s: String): String = "<" + s + ">"
            }

            class Scope {
                val items = mutableListOf<String>()

                fun add(s: String) {
                    items.add(s)
                }
            }

            fun build(script: Scope.() -> Unit): Scope {
                val s = Scope()
                s.script()
                return s
            }

            class Owner(val prefix: String) {
                val stamp = "!"

                fun mark(s: String): String = prefix + s + stamp

                fun run(): String {
                    val box = Box().apply { label = mark("applied") + tag("t") }
                    val built =
                        build {
                            add(mark("one"))
                            add(prefix + "two")
                            this.add(stamp)
                            items.add(mark(box.label))
                        }
                    return built.items.joinToString(",")
                }
            }

            fun probe(): String = Owner("p:").run()
            """,
            "p:one!,p:two,!,p:p:applied!<t>!",
        )
    }
}
