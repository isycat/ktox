package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Regressions for PLAIN-FIELD rename lowering (a bare `@NativeName` on a property): the rewrite is
 * position-agnostic (read, assignment LHS, compound LHS, statement ++/--). A DOTTED final
 * (`@NativeName("a.b")`) is a flattened alias that misrepresents the native API and is rejected
 * LOUDLY — the types must model the intermediate object faithfully instead.
 */
class LoweringFieldRenameTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-field-rename-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `a renamed field rewrites reads, writes, compound writes and inc-dec`() {
        val lua =
            transpile(
                """
                class Counter {
                    @NativeName("hits_total")
                    var hits: Int = 0
                }

                fun exercise(c: Counter): Int {
                    c.hits = 5
                    c.hits += 2
                    c.hits++
                    return c.hits
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("c.hits_total = 5"), "plain write must use the native field:\n$lua")
        assertTrue(
            lua.contains("c.hits_total = ktox_wrap32(c.hits_total + 2)"),
            "compound write must use the native field on both sides:\n$lua",
        )
        assertTrue(lua.contains("c.hits_total = ktox_wrap32(c.hits_total + 1)"), "++ must use the native field:\n$lua")
        assertTrue(lua.contains("return c.hits_total"), "read must use the native field:\n$lua")
        assertFalse(lua.contains("c.hits\n") || lua.contains("c.hits "), "the source field name must not survive:\n$lua")
    }

    @Test
    fun `a token compound-assign resolves the operator method's @NativeName via the stamp`() {
        val lua =
            transpile(
                """
                class Bag {
                    @NativeName("Append")
                    operator fun plusAssign(x: Int) {}
                }

                fun fill(b: Bag) {
                    b += 3
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("b:Append(3)"), "renamed operator method must emit the native name:\n$lua")
        assertFalse(lua.contains("plusAssign"), "the source operator name must not survive:\n$lua")
    }

    @Test
    fun `a nested-object member chain needs no rename and emits verbatim`() {
        // The FAITHFUL modeling of a nested native object: plain member access, nothing to rewrite.
        val lua =
            transpile(
                """
                class WidgetStyle {
                    var clip: String = ""
                }

                class Widget {
                    val style: WidgetStyle = WidgetStyle()
                }

                fun sweep(w: Widget, v: String) {
                    w.style.clip = v
                    val cur = w.style.clip
                }
                """.trimIndent(),
            )
        assertTrue(lua.contains("w.style.clip = v"), "nested write must emit the plain chain:\n$lua")
        assertTrue(lua.contains("local cur = w.style.clip"), "nested read must emit the plain chain:\n$lua")
    }

    @Test
    fun `a dotted @NativeName field is rejected loudly, never spliced`() {
        // A flattened alias for a nested native path misrepresents the API being typed.
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    class Widget {
                        @NativeName("style.clip")
                        var styleClip: String = ""
                    }

                    fun sweep(w: Widget, v: String) {
                        w.styleClip = v
                    }
                    """.trimIndent(),
                )
            }
        assertContains(failure.message ?: "", "style.clip")
        assertContains(failure.message ?: "", "faithfully")
    }
}
