package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerScopeFunctionsTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-test").toFile()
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
    // ktox-lib require injection
    // -------------------------------------------------------------------------

    @Test
    fun `file with also emits ktox-lib require`() {
        val lua = transpileSource(
            """
            fun test(x: Any) {
                x.also { println(it) }
            }
            """.trimIndent()
        )
        assertContains(lua, """require("ktox-lib")""")
    }

    @Test
    fun `file always emits ktox-lib require for sourcemap registration`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int {
                return x + 1
            }
            """.trimIndent()
        )
        assertContains(lua, """require("ktox-lib")""")
    }

    // -------------------------------------------------------------------------
    // also
    // -------------------------------------------------------------------------

    @Test
    fun `also with implicit it`() {
        val lua = transpileSource(
            """
            fun test(x: Any) {
                x.also { println(it) }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_also(x, function(it)")
        assertContains(lua, "return println(it)")
    }

    @Test
    fun `also with explicit param`() {
        val lua = transpileSource(
            """
            fun test(x: Any) {
                x.also { item -> println(item) }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_also(x, function(item)")
        assertContains(lua, "return println(item)")
    }

    @Test
    fun `also with parenthesised lambda`() {
        val lua = transpileSource(
            """
            fun test(x: Any) {
                x.also({ println(it) })
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_also(x, function(it)")
    }

    @Test
    fun `null-safe also as statement uses ktox_safe_call`() {
        val lua = transpileSource(
            """
            fun test(x: Any?) {
                x?.also { println(it) }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_safe_call(x, function(it)")
        assertFalse(lua.contains("x ~= nil and ktox_also(x"), "statement form should use ktox_safe_call, not double-eval pattern")
    }

    @Test
    fun `null-safe also in local variable assignment uses ktox_also in null-safe chain`() {
        val lua = transpileSource(
            """
            fun test(x: Any?): Any? {
                val result = x?.also { println(it) }
                return result
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_also(__t0, function(it)")
        assertFalse(lua.contains("__t0:also"), "Scope function should use ktox_also, not :also")
    }

    @Test
    fun `also assigned to val`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int {
                val result = x.also { println(it) }
                return result
            }
            """.trimIndent()
        )
        assertContains(lua, "local result = ktox_also(x, function(it)")
    }

    // -------------------------------------------------------------------------
    // let
    // -------------------------------------------------------------------------

    @Test
    fun `let with implicit it`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int {
                return x.let { it * 2 }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_let(x, function(it)")
        assertContains(lua, "return it * 2")
    }

    @Test
    fun `let with explicit param`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int {
                return x.let { n -> n + 1 }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_let(x, function(n)")
        assertContains(lua, "return n + 1")
    }

    @Test
    fun `null-safe let`() {
        val lua = transpileSource(
            """
            fun test(x: Int?): Int {
                return x?.let { it * 2 } ?: 0
            }
            """.trimIndent()
        )
        assertContains(lua, "x ~= nil and ktox_let(x, function(it)")
    }

    @Test
    fun `null-safe let as statement uses ktox_safe_call`() {
        val lua = transpileSource(
            """
            fun test(x: Int?) {
                x?.let { println(it) }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_safe_call(x, function(it)")
        assertFalse(lua.contains("x ~= nil and ktox_let(x"), "statement form should use ktox_safe_call, not double-eval pattern")
    }

    @Test
    fun `null-safe let with complex receiver as statement evaluates receiver once`() {
        val lua = transpileSource(
            """
            fun getPlayer(id: Int): String? = null
            fun test(id: Int) {
                getPlayer(id)?.let { player -> println(player) }
            }
            """.trimIndent()
        )
        // Receiver should appear only once — inside ktox_safe_call, not in a duplicate nil check
        assertContains(lua, "ktox_safe_call(getPlayer(id), function(player)")
        assertFalse(lua.contains("getPlayer(id) ~= nil"), "complex receiver must not be evaluated twice")
    }

    @Test
    fun `null-safe run as statement uses ktox_safe_call`() {
        val lua = transpileSource(
            """
            class Box(var value: Int)
            fun test(box: Box?) {
                box?.run { value = 42 }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_safe_call(box, function(self)")
        assertFalse(lua.contains("box ~= nil and"), "statement form should use ktox_safe_call, not double-eval pattern")
    }

    // -------------------------------------------------------------------------
    // takeIf
    // -------------------------------------------------------------------------

    @Test
    fun `takeIf with implicit it`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int? {
                return x.takeIf { it > 0 }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_takeIf(x, function(it)")
        assertContains(lua, "return it > 0")
    }

    @Test
    fun `takeIf with explicit param`() {
        val lua = transpileSource(
            """
            fun test(x: Int): Int? {
                return x.takeIf { n -> n > 0 }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_takeIf(x, function(n)")
        assertContains(lua, "return n > 0")
    }

    @Test
    fun `null-safe takeIf`() {
        val lua = transpileSource(
            """
            fun test(x: Int?): Int? {
                return x?.takeIf { it > 0 }
            }
            """.trimIndent()
        )
        assertContains(lua, "x ~= nil and ktox_takeIf(x, function(it)")
    }
}
