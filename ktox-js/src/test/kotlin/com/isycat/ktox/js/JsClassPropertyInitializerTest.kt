package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #46: EVERY `val/var x = expr` declared in a CLASS body was missing from
 * the emitted JS constructor — panels, maps, lists, even literal ints started `undefined`.
 * Constructor-parameter fields and object members emitted correctly; only body-declared
 * property initializers were dropped. checkJsOutput cannot catch it (the output parses).
 */
class JsClassPropertyInitializerTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-class-prop-init-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `class body property initializers emit into the constructor`() {
        val js =
            transpileSource(
                """
                class Frame(val id: Int) {
                    val slots = mutableListOf<String>()
                    var count = 0
                    val label = "frame_" + id

                    fun use(): Int {
                        return count
                    }
                }
                """.trimIndent(),
            )
        assertTrue(js.contains("this.slots = []"), "list initializer must emit into the constructor:\n$js")
        assertTrue(js.contains("this.count = 0"), "literal initializer must emit into the constructor:\n$js")
        assertTrue(
            // `id` may render as the ctor param or the just-assigned field — both are correct.
            js.contains("this.label = \"frame_\" + id") || js.contains("this.label = \"frame_\" + this.id"),
            "computed initializer must emit into the constructor (after param fields):\n$js",
        )
        assertTrue(js.contains("this.id = id"), "ctor param field must still emit:\n$js")
    }

    @Test
    fun `initializers emit before init block statements`() {
        val js =
            transpileSource(
                """
                class Widget {
                    var ready = false

                    init {
                        ready = true
                    }
                }
                """.trimIndent(),
            )
        val propIdx = js.indexOf("this.ready = false")
        val initIdx = js.indexOf("this.ready = true")
        assertTrue(propIdx >= 0, "property initializer must emit:\n$js")
        assertTrue(initIdx >= 0, "init-block assignment must emit:\n$js")
        assertTrue(propIdx < initIdx, "property initializers must run BEFORE init blocks (Kotlin order):\n$js")
    }
}
