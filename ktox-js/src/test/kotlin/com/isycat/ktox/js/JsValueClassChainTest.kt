package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #44 face (b): value-class `.value` reads unwrap on simple receivers but
 * SURVIVED on `!!`-chained ones (`this.unit!!.entityId.value` kept `.value` — undefined at
 * runtime, the emitted member IS the raw value).
 */
class JsValueClassChainTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-value-chain-test").toFile()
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
    fun `value-class dot-value unwraps through a not-null-asserted member chain`() {
        val js =
            transpileSource(
                """
                value class EntityIndex(val value: Int)

                class Unit3(val entityId: EntityIndex)

                class Holder {
                    var unit: Unit3? = null

                    fun read(): Int {
                        return this.unit!!.entityId.value
                    }
                }
                """,
            )
        assertTrue(js.contains("return this.unit.entityId;"), "value-class .value must lower to identity through a !! chain:\n$js")
    }

    @Test
    fun `value-class dot-value unwraps on a not-null-asserted local`() {
        val js =
            transpileSource(
                """
                value class EntityIndex(val value: Int)

                fun read(idx: EntityIndex?): Int {
                    return idx!!.value
                }
                """,
            )
        assertTrue(js.contains("return idx;"), "value-class .value must lower to identity on a !! local:\n$js")
    }
}
