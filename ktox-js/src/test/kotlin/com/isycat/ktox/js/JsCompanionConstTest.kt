package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A bare reference to a companion-object `const val` from inside a class method must be qualified
 * `ClassName.MEMBER` — the companion member is emitted as a `static` class field, so a bare
 * identifier would be a ReferenceError at runtime. (This crashed the example's AbilitySlotView
 * (`SILENCE_GLYPH`) and CooldownDisplay (`READY_EPSILON_SECONDS`) panorama views in-game.)
 */
class JsCompanionConstTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before fun setUp() { transpiler = KotlinToJsTranspiler(); tempDir = Files.createTempDirectory("ktox-js-companion").toFile() }
    @After fun tearDown() { transpiler.close(); tempDir.deleteRecursively() }

    @Test
    fun `bare companion const is qualified with the class name`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            class View {
                fun render(): String = GLYPH

                companion object {
                    private const val GLYPH = "x"
                }
            }
            """.trimIndent(),
        )
        val js = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(js.contains("return View.GLYPH"), "companion const must be qualified View.GLYPH:\n$js")
        assertFalse(Regex("return GLYPH\b").containsMatchIn(js), "must not be a bare ReferenceError:\n$js")
    }

    @Test
    fun `bare companion const in a comparison is qualified`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            class Timer {
                fun ready(t: Double): Boolean = t > EPSILON

                companion object {
                    private const val EPSILON = 0.05
                }
            }
            """.trimIndent(),
        )
        val js = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(js.contains("Timer.EPSILON"), "companion const must be qualified Timer.EPSILON:\n$js")
    }

    @Test
    fun `a local that shadows a companion const stays bare`() {
        val file = File(tempDir, "Test.kt")
        file.writeText(
            """
            class View {
                fun render(): String {
                    val GLYPH = "local"
                    return GLYPH
                }

                companion object {
                    private const val GLYPH = "x"
                }
            }
            """.trimIndent(),
        )
        val js = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertFalse(js.contains("View.GLYPH"), "a closer local must shadow the companion const:\n$js")
    }
}
