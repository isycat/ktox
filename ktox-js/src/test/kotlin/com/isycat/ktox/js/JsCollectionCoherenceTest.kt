package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * JS parity for pocket2 KTOX-ISSUES #43 + #31 + #47: stdlib collection-class constructors map to
 * native containers, and `Map.entries` elements support BOTH `[k, v]` destructuring and
 * `.key`/`.value` property reads.
 */
class JsCollectionCoherenceTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-collection-coherence-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `collection class constructors map to native containers`() {
        val js =
            transpileSource(
                """
                fun make(): Int {
                    val s = HashSet<String>()
                    val m = HashMap<String, Int>()
                    val l = ArrayList<String>()
                    s.add("x")
                    m.put("k", 1)
                    l.add("y")
                    return l.size
                }
                """,
            )
        assertTrue(js.contains("new Set()"), "HashSet() → new Set():\n$js")
        assertTrue(js.contains("new Map()"), "HashMap() → new Map():\n$js")
        assertTrue(js.contains("= []") || js.contains("= [];"), "ArrayList() → []:\n$js")
        assertTrue(!js.contains("new HashSet"), "no nil HashSet global:\n$js")
        assertTrue(!js.contains("new HashMap"), "no nil HashMap global:\n$js")
        assertTrue(js.contains("m.set(\"k\", 1)"), "put maps to native Map.set:\n$js")
    }

    @Test
    fun `mapOf pair arguments render as entry arrays, never verbatim to`() {
        // pocket2 KTOX-ISSUES #25: the infix `to` survived into the JS (SyntaxError).
        val js =
            transpileSource(
                """
                class Config {
                    val units = mutableMapOf(
                        "0" to 1,
                        "1" to 2,
                    )
                }
                """,
            )
        assertTrue(
            js.contains("new Map([[\"0\", 1], [\"1\", 2]])"),
            "mapOf pairs must render as [k, v] entry arrays:\n$js",
        )
        assertTrue(!js.contains(" to "), "no verbatim `to` in JS output:\n$js")
    }

    @Test
    fun `entries elements carry key and value for property reads`() {
        val js =
            transpileSource(
                """
                fun expired(timers: MutableMap<String, Float>, now: Float): List<String> {
                    return timers.entries.filter { it.value <= now }.map { it.key }
                }
                """,
            )
        assertTrue(
            js.contains("e.key = e[0]") && js.contains("e.value = e[1]"),
            "entries elements must carry .key/.value for the emitted property reads:\n$js",
        )
        assertTrue(js.contains("it.value") && js.contains("it.key"), "consumer reads:\n$js")
    }
}
