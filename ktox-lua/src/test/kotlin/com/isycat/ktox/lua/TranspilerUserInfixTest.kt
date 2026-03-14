package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for user-defined infix member functions.
 *
 * User-defined infix functions declared inside a class are dispatched as
 * colon-style method calls: `a infixFn b` → `a:infixFn(b)`.
 *
 * Top-level infix functions (free or extension) are dispatched as plain
 * function calls: `a infixFn b` → `infixFn(a, b)`.
 */
class TranspilerUserInfixTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-infix-test").toFile()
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

    // -------------------------------------------------------------------------
    // Infix member function dispatch
    // -------------------------------------------------------------------------

    @Test
    fun `infix member function dispatches as colon call`() {
        val lua = transpileSource(
            """
            class Vec {
                infix fun dot(other: Vec): Int = 0
            }

            fun test(a: Vec, b: Vec) {
                val d = a dot b
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(a, b)
                local d = a:dot(b)
            end
            """.trimIndent().trim()
        )
        assertFalse(lua.contains("dot(a, b)"), "infix member must not emit as free function call")
    }

    @Test
    fun `multiple infix member functions on same class`() {
        val lua = transpileSource(
            """
            class Vec(val x: Int, val y: Int) {
                infix fun dot(other: Vec): Int = x * other.x + y * other.y
                infix fun cross(other: Vec): Int = x * other.y - y * other.x
            }

            fun test(u: Vec, v: Vec) {
                val d = u dot v
                val c = u cross v
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(u, v)
                local d = u:dot(v)
                local c = u:cross(v)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `infix member function is correctly defined with colon syntax`() {
        val lua = transpileSource(
            """
            class Vec(val x: Int, val y: Int) {
                infix fun dot(other: Vec): Int = x * other.x + y * other.y
            }
            """.trimIndent()
        )
        // The transpiler emits member-property references without the `self.` prefix
        // (this is the current behaviour; see LANGUAGE_COVERAGE.md §9 for context).
        assertContains(
            lua,
            """
            function Vec:dot(other)
                return x * other.x + y * other.y
            end
            """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Top-level infix extension function dispatch
    // -------------------------------------------------------------------------

    @Test
    fun `infix extension function on String class dispatches correctly`() {
        val lua = transpileSource(
            """
            infix fun String.concat(other: String): String = this + other

            fun test(s: String) {
                val c = s concat "world"
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function string_concat(self, other)
                return self + other
            end
            """.trimIndent().trim()
        )
        assertContains(
            lua,
            """
            function test(s)
                local c = string_concat(s, "world")
            end
            """.trimIndent().trim()
        )
    }
}
