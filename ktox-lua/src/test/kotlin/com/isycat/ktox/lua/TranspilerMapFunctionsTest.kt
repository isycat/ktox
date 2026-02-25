package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerMapFunctionsTest {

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
        return transpiler.transpile(file)
    }

    // -------------------------------------------------------------------------
    // Map constructors → Lua table literals
    // -------------------------------------------------------------------------

    @Test
    fun `mapOf with pairs emits Lua key-value table`() {
        val lua = transpileSource(
            """
            fun test(): Map<String, Int> = mapOf("a" to 1, "b" to 2)
            """.trimIndent()
        )
        assertContains(lua, """["a"] = 1""")
        assertContains(lua, """["b"] = 2""")
        assertFalse(lua.contains("mapOf("), "mapOf must not appear in Lua output")
    }

    @Test
    fun `mapOf empty emits empty table`() {
        val lua = transpileSource(
            """
            fun test(): Map<String, Int> = mapOf()
            """.trimIndent()
        )
        assertContains(lua, "{}")
        assertFalse(lua.contains("mapOf("), "mapOf must not appear in Lua output")
    }

    @Test
    fun `mutableMapOf with pairs emits Lua key-value table`() {
        val lua = transpileSource(
            """
            fun test(): MutableMap<String, Int> = mutableMapOf("x" to 10)
            """.trimIndent()
        )
        assertContains(lua, """["x"] = 10""")
        assertFalse(lua.contains("mutableMapOf("), "mutableMapOf must not appear in Lua output")
    }

    @Test
    fun `emptyMap emits empty table`() {
        val lua = transpileSource(
            """
            fun test(): Map<String, Int> = emptyMap()
            """.trimIndent()
        )
        assertContains(lua, "{}")
        assertFalse(lua.contains("emptyMap("), "emptyMap must not appear in Lua output")
    }

    // -------------------------------------------------------------------------
    // ktox-lib auto-require triggered by map operations
    // -------------------------------------------------------------------------

    @Test
    fun `file using containsKey emits ktox-lib require`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>) = m.containsKey("a")
            """.trimIndent()
        )
        assertContains(lua, """require("ktox-lib")""")
    }

    @Test
    fun `file accessing dot keys property emits ktox-lib require`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>) = m.keys
            """.trimIndent()
        )
        assertContains(lua, """require("ktox-lib")""")
    }

    // -------------------------------------------------------------------------
    // containsKey / containsValue
    // -------------------------------------------------------------------------

    @Test
    fun `containsKey emits ktox_containsKey call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Boolean = m.containsKey("k")
            """.trimIndent()
        )
        assertContains(lua, """ktox_containsKey(m, "k")""")
        assertFalse(lua.contains("m:containsKey"), "should not use colon syntax")
    }

    @Test
    fun `containsValue emits ktox_containsValue call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Boolean = m.containsValue(42)
            """.trimIndent()
        )
        assertContains(lua, "ktox_containsValue(m, 42)")
    }

    // -------------------------------------------------------------------------
    // getOrDefault / getOrElse
    // -------------------------------------------------------------------------

    @Test
    fun `getOrDefault emits ktox_getOrDefault call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Int = m.getOrDefault("k", 0)
            """.trimIndent()
        )
        assertContains(lua, """ktox_getOrDefault(m, "k", 0)""")
    }

    @Test
    fun `getOrElse emits ktox_getOrElse call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Int = m.getOrElse("k") { 99 }
            """.trimIndent()
        )
        assertContains(lua, """ktox_getOrElse(m, "k", function()""")
    }

    // -------------------------------------------------------------------------
    // mapValues / mapKeys
    // -------------------------------------------------------------------------

    @Test
    fun `mapValues emits ktox_mapValues call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Map<String, Int> = m.mapValues { k, v -> v * 2 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapValues(m, function(k, v)")
    }

    @Test
    fun `mapKeys emits ktox_mapKeys call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Map<String, Int> = m.mapKeys { k, v -> k + "_new" }
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapKeys(m, function(k, v)")
    }

    // -------------------------------------------------------------------------
    // filterKeys / filterValues
    // -------------------------------------------------------------------------

    @Test
    fun `filterKeys emits ktox_filterKeys call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Map<String, Int> = m.filterKeys { k -> k != "x" }
            """.trimIndent()
        )
        assertContains(lua, "ktox_filterKeys(m, function(k)")
    }

    @Test
    fun `filterValues emits ktox_filterValues call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Map<String, Int> = m.filterValues { v -> v > 0 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_filterValues(m, function(v)")
    }

    // -------------------------------------------------------------------------
    // toMap
    // -------------------------------------------------------------------------

    @Test
    fun `toMap emits ktox_toMap call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Map<String, Int> = m.toMap()
            """.trimIndent()
        )
        assertContains(lua, "ktox_toMap(m)")
        assertFalse(lua.contains("m:toMap"), "should not use colon syntax")
    }

    // -------------------------------------------------------------------------
    // .keys / .values / .entries property accesses
    // -------------------------------------------------------------------------

    @Test
    fun `dot keys property maps to ktox_keys call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>) = m.keys
            """.trimIndent()
        )
        assertContains(lua, "ktox_keys(m)")
        assertFalse(lua.contains("m.keys"), ".keys must not appear as a field access in Lua output")
    }

    @Test
    fun `dot values property maps to ktox_values call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>) = m.values
            """.trimIndent()
        )
        assertContains(lua, "ktox_values(m)")
        assertFalse(lua.contains("m.values"), ".values must not appear as a field access in Lua output")
    }

    @Test
    fun `dot entries property maps to ktox_entries call`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>) = m.entries
            """.trimIndent()
        )
        assertContains(lua, "ktox_entries(m)")
        assertFalse(lua.contains("m.entries"), ".entries must not appear as a field access in Lua output")
    }

    // -------------------------------------------------------------------------
    // to infix operator (Pair creation)
    // -------------------------------------------------------------------------

    @Test
    fun `to infix outside mapOf emits Lua pair table`() {
        val lua = transpileSource(
            """
            fun test(): Pair<String, Int> = "hello" to 42
            """.trimIndent()
        )
        assertContains(lua, """{"hello", 42}""")
        assertFalse(lua.contains(""" to """), "`to` must not appear as infix in Lua output")
    }
}
