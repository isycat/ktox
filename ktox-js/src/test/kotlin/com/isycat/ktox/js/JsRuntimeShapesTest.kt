package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #48 + #50 + #51 — JS runtime-shape bugs.
 */
class JsRuntimeShapesTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-runtime-shapes-test").toFile()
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
    fun `custom-getter property declaration matches its call sites - issue 48`() {
        // Core resolves every USE of a custom-accessor property to a getXxx() CALL; the old
        // ES6 `get xxx()` declaration never matched ("this.getHeroId is not a function").
        val js =
            transpileSource(
                """
                class View(val raw: Int) {
                    val heroId get() = raw * 2

                    fun use(): Int {
                        return heroId + 1
                    }
                }
                """,
            )
        assertContains(js, "getHeroId() {")
        assertContains(js, "this.getHeroId() + 1")
        assertFalse(js.contains("get heroId()"), "no mismatched ES6 getter declaration:\n$js")
    }

    @Test
    fun `statement run blocks emit plain scoped blocks - issue 50`() {
        val js =
            transpileSource(
                """
                fun h() {
                    run { print("a") }
                    run { print("b") }
                }
                """,
            )
        assertFalse(js.contains("run("), "no call to a nonexistent run global:\n$js")
    }

    @Test
    fun `expression run emits an arrow IIFE - issue 50`() {
        val js =
            transpileSource(
                """
                fun v(): Int {
                    val x = run { 41 + 1 }
                    return x
                }
                """,
            )
        assertFalse(js.contains("run("), "no call to a nonexistent run global:\n$js")
        assertTrue(js.contains(")()"), "expression run must be an IIFE:\n$js")
    }

    @Test
    fun `null comparisons are loose so undefined is caught - issue 51`() {
        // Kotlin has no `undefined`, and panorama engine APIs return it constantly: a STRICT
        // === null silently passed undefined through every null guard.
        val js =
            transpileSource(
                """
                fun guard(v: Int?): Boolean {
                    if (v == null) {
                        return false
                    }
                    return v != null
                }
                """,
            )
        assertContains(js, "v == null")
        assertContains(js, "v != null")
        assertFalse(js.contains("=== null") || js.contains("!== null"), "no strict null compares:\n$js")
    }

    @Test
    fun `non-null equality stays strict - issue 51`() {
        val js =
            transpileSource(
                """
                fun same(a: Int, b: Int): Boolean {
                    return a == b
                }
                """,
            )
        assertContains(js, "a === b")
    }
}
