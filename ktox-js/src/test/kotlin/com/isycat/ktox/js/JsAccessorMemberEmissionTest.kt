package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/**
 * Accessor-bodied member properties (`val x get() = …`) must emit as `getX()`/`setX()` METHODS
 * on EVERY emission path — not only when JsClassTranspiler renders the class itself, but also
 * when a pipeline DELEGATES member declarations to the property transpiler (a view transpiler's
 * non-selector members, a plain object's members). Dropping them silently shipped declarations
 * whose getter reads threw "this.getX is not a function" at first live use (pocket2 KTOX-ISSUES
 * #124: PlayerFrame.heroId/order/rootPanel vanished from the emitted view class).
 */
class JsAccessorMemberEmissionTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-test").toFile()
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
    fun `class getter property emits a getX method`() {
        val js =
            transpileSource(
                """
                class Frame {
                    val order: Int get() = 42
                }
                """.trimIndent(),
            )
        assertContains(js, "getOrder()")
        assertContains(js, "return 42")
    }

    @Test
    fun `object getter property emits a getX method`() {
        val js =
            transpileSource(
                """
                object Frame {
                    val order: Int get() = 42
                }
                """.trimIndent(),
            )
        assertContains(js, "getOrder()")
        assertContains(js, "return 42")
    }

    @Test
    fun `object block-body getter with backing member emits`() {
        val js =
            transpileSource(
                """
                object Frame {
                    private var cached: Int? = null

                    val order: Int? get() {
                        if (cached == null) cached = 7
                        return cached
                    }
                }
                """.trimIndent(),
            )
        assertContains(js, "getOrder()")
    }

    @Test
    fun `class setter property emits a setX method`() {
        val js =
            transpileSource(
                """
                class Frame {
                    var width: Int = 0
                        set(value) { field = value }
                }
                """.trimIndent(),
            )
        assertContains(js, "setWidth(value)")
    }
}
