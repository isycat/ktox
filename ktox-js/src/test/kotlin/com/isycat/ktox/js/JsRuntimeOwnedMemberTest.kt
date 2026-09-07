package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A call to a member of a class the RUNTIME provides — the JDK's behind a Kotlin alias (`HashMap`,
 * `ArrayList`, `StringBuilder`) or the standard library's (`MutableMap`, `MutableList`, `Random`) —
 * keeps the runtime's face whatever the member's overloads: it lowers to the JS the runtime
 * mapping always produced, never to a descriptor-suffixed name.
 *
 * `java.util.HashMap` declares `remove(Object)` beside `remove(Object, Object)`, so the frontend's
 * slot space calls `remove` contested, and `scripted.remove(unitName)` emitted
 * `this.scripted.remove_K(unitName)` — a TypeError on the `Map` the runtime's map is, silent at
 * transpile time (the live addon's QuestNpcs shape). Executed under node.
 */
class JsRuntimeOwnedMemberTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-runtime-owned-member").toFile()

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

    private fun assertRuns(
        js: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "runtime-owned-member.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output\n$js")
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ): String {
        val js = transpile(source)
        assertRuns(js, expected)
        return js
    }

    @Test
    fun `HashMap remove on a class field lowers to the runtime's delete`() {
        val js =
            assertProbe(
                """
                class Npcs {
                    private val scripted = HashMap<String, String>()

                    fun converse(unitName: String, promptId: String) {
                        scripted[unitName] = promptId
                    }

                    fun endScript(unitName: String): String? = scripted.remove(unitName)

                    fun owns(unitName: String): Boolean = scripted.containsKey(unitName)
                }

                fun probe(): String {
                    val npcs = Npcs()
                    npcs.converse("tinker", "greet")
                    val ended = npcs.endScript("tinker")
                    return (ended ?: "-") + " " + npcs.owns("tinker") + " " + (npcs.endScript("tinker") ?: "-")
                }
                """,
                "greet false -",
            )
        assertContains(js, ".delete(", message = "the JDK member keeps the runtime's lowering:\n$js")
        assertTrue(!js.contains("remove_K"), "no descriptor suffix on a JDK member:\n$js")
    }

    @Test
    fun `MutableMap remove and the MutableList faces keep their lowerings`() {
        assertProbe(
            """
            fun probe(): String {
                val m: MutableMap<String, Int> = mutableMapOf("a" to 1, "b" to 2)
                val removed = m.remove("a")
                val l = mutableListOf("a", "b", "c")
                val gone = l.remove("b")
                val first = l.removeAt(0)
                l.add("d")
                l.add(0, "z")
                return "" + removed + " " + m.size + " " + m.containsKey("a") + " | " + gone + " " + first + " " + l.joinToString(",")
            }
            """,
            "1 1 false | true a z,c,d",
        )
    }

    @Test
    fun `ArrayList add, add at index and remove lower to the array operations`() {
        val js =
            assertProbe(
                """
                fun probe(): String {
                    val l = ArrayList<String>()
                    l.add("a")
                    l.add("b")
                    l.add(0, "z")
                    val removed = l.remove("a")
                    return "" + removed + " " + l.joinToString(",") + " " + l.size
                }
                """,
                "true z,b 2",
            )
        assertContains(js, "l.splice(0, 0, \"z\")", message = "java.util.ArrayList.add(int, E) keeps the runtime's lowering:\n$js")
        assertTrue(!js.contains("add_Int"), "no descriptor suffix on a JDK member:\n$js")
    }

    @Test
    fun `String substring overloads keep the string lowering`() {
        assertProbe(
            """
            fun probe(): String {
                val s = "hello world"
                return s.substring(6) + "|" + s.substring(0, 5)
            }
            """,
            "world|hello",
        )
    }

    @Test
    fun `the stdlib Random object's overloaded nextInt keeps its lowering`() {
        val js =
            assertProbe(
                """
                import kotlin.random.Random

                fun probe(): String = "" + Random.nextInt(1, 2)
                """,
                "1",
            )
        assertTrue(!js.contains("nextInt_"), "a compiled stdlib class is the runtime's:\n$js")
    }

    /**
     * `StringBuilder` has no lowering in this target (`new StringBuilder()` is a ReferenceError), so
     * only the emitted face is asserted: `java.lang.StringBuilder.append` has a dozen overloads, and
     * every one of them keeps the runtime's name.
     */
    @Test
    fun `StringBuilder append overloads keep the runtime's name`() {
        val js =
            transpile(
                """
                fun probe(): String {
                    val sb = StringBuilder()
                    sb.append("x")
                    sb.append(1)
                    return sb.toString()
                }
                """,
            )
        assertContains(js, "sb.append(\"x\")", message = js)
        assertContains(js, "sb.append(1)", message = js)
        assertTrue(!js.contains("append_"), "no descriptor suffix on a JDK member:\n$js")
    }
}
