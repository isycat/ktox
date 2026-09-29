package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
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
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    // -------------------------------------------------------------------------
    // Map constructors → ktox_mapOf({{key, value}, ...}) — the ORDERED map. The `{[k] = v}`
    // literal put every entry in the hash part, so iteration order was pairs() order where
    // Kotlin's mapOf is a LinkedHashMap.
    // -------------------------------------------------------------------------

    @Test
    fun `mapOf with pairs emits an ordered ktox_mapOf construction`() {
        val lua = transpileSource(
            """
            fun test(): Map<String, Int> = mapOf("a" to 1, "b" to 2)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_mapOf({{"a", 1}, {"b", 2}})
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains(" mapOf("), "bare mapOf must not appear in Lua output")
    }

    @Test
    fun `mapOf empty emits an empty ordered map`() {
        val lua = transpileSource(
            """
            fun test(): Map<String, Int> = mapOf()
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapOf()")
        assertFalse(lua.contains(" mapOf("), "bare mapOf must not appear in Lua output")
    }

    @Test
    fun `mutableMapOf with pairs emits an ordered ktox_mapOf construction`() {
        val lua = transpileSource(
            """
            fun test(): MutableMap<String, Int> = mutableMapOf("x" to 10)
            """.trimIndent()
        )
        assertContains(lua, """ktox_mapOf({{"x", 10}})""")
        assertFalse(lua.contains("mutableMapOf("), "mutableMapOf must not appear in Lua output")
    }

    @Test
    fun `HashMap and LinkedHashMap constructors emit the empty ordered map`() {
        val lua = transpileSource(
            """
            fun test(): Int {
                val a = HashMap<String, Int>()
                val b = LinkedHashMap<String, Int>()
                a["x"] = 1
                b["y"] = 2
                return a.size + b.size
            }
            """.trimIndent()
        )
        assertContains(lua, "local a = ktox_mapOf()")
        assertContains(lua, "local b = ktox_mapOf()")
    }

    @Test
    fun `emptyMap emits an empty ordered map`() {
        val lua = transpileSource(
            """
            fun test(): Map<String, Int> = emptyMap()
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapOf()")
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
    fun `to infix outside mapOf builds the runtime's Pair`() {
        val lua = transpileSource(
            """
            fun test(): Pair<String, Int> = "hello" to 42
            """.trimIndent()
        )
        assertContains(lua, """ktox_pairOf("hello", 42)""")
        assertFalse(lua.contains(""" to """), "`to` must not appear as infix in Lua output")
    }

    // -------------------------------------------------------------------------
    // forEach on map entries  { (k, v) -> }
    // -------------------------------------------------------------------------

    @Test
    fun `forEach with destructuring lambda emits ktox_mapForEach`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>) { m.forEach { (k, v) -> println(k) } }
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapForEach(m, function(k, v)")
        assertFalse(lua.contains("ktox_forEach(m"), "should use map variant, not sequence variant")
    }

    @Test
    fun `forEach without destructuring still emits ktox_forEach`() {
        val lua = transpileSource(
            """
            fun test(t: List<Int>) { t.forEach { it -> println(it) } }
            """.trimIndent()
        )
        assertContains(lua, "ktox_forEach(t, function(it)")
        assertFalse(lua.contains("ktox_mapForEach"), "plain lambda must not use map variant")
    }

    // -------------------------------------------------------------------------
    // filter on map entries  { (k, v) -> }
    // -------------------------------------------------------------------------

    @Test
    fun `filter with destructuring lambda emits ktox_mapFilter`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>) = m.filter { (k, v) -> v > 0 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapFilter(m, function(k, v)")
        assertFalse(lua.contains("ktox_filter(m"), "should use map variant")
    }

    // -------------------------------------------------------------------------
    // any / all / none on map entries  { (k, v) -> }
    // -------------------------------------------------------------------------

    @Test
    fun `any with destructuring lambda emits ktox_mapAny`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Boolean = m.any { (k, v) -> v > 10 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapAny(m, function(k, v)")
    }

    @Test
    fun `all with destructuring lambda emits ktox_mapAll`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Boolean = m.all { (k, v) -> v > 0 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapAll(m, function(k, v)")
    }

    @Test
    fun `none with destructuring lambda emits ktox_mapNone`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Boolean = m.none { (k, v) -> v < 0 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapNone(m, function(k, v)")
    }

    // -------------------------------------------------------------------------
    // count on map entries  { (k, v) -> }
    // -------------------------------------------------------------------------

    @Test
    fun `count with destructuring lambda emits ktox_mapCount`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Int = m.count { (k, v) -> v >= 15 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapCount(m, function(k, v)")
    }

    @Test
    fun `count no-arg on map emits ktox_count`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Int = m.count()
            """.trimIndent()
        )
        assertContains(lua, "ktox_count(m)")
    }

    // -------------------------------------------------------------------------
    // isEmpty / isNotEmpty
    // -------------------------------------------------------------------------

    @Test
    fun `isEmpty emits ktox_isEmpty`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Boolean = m.isEmpty()
            """.trimIndent()
        )
        assertContains(lua, "ktox_isEmpty(m)")
        assertContains(lua, """require("ktox-lib")""")
    }

    @Test
    fun `isNotEmpty emits ktox_isNotEmpty`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Boolean = m.isNotEmpty()
            """.trimIndent()
        )
        assertContains(lua, "ktox_isNotEmpty(m)")
    }

    // -------------------------------------------------------------------------
    // getOrPut
    // -------------------------------------------------------------------------

    @Test
    fun `getOrPut emits ktox_getOrPut`() {
        val lua = transpileSource(
            """
            fun test(m: MutableMap<String, Int>): Int = m.getOrPut("k") { 0 }
            """.trimIndent()
        )
        assertContains(lua, """ktox_getOrPut(m, "k", function()""")
        assertContains(lua, """require("ktox-lib")""")
    }

    // -------------------------------------------------------------------------
    // Destructuring lambda parameter expansion
    // -------------------------------------------------------------------------

    @Test
    fun `destructuring lambda params are expanded to individual Lua params`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>) = m.filter { (k, v) -> v > 2 }
            """.trimIndent()
        )
        // { (k, v) -> } against a (key, value) helper must expand to function(k, v), not function(_)
        assertContains(lua, "function(k, v)")
        assertFalse(lua.contains("function(_)"), "destructuring must not collapse to underscore")
    }

    /**
     * `mapValues`/`mapKeys` take ONE `Map.Entry`, so a destructured parameter UNPACKS that entry —
     * it does not become two positional parameters. This test used to assert the opposite, and the
     * two-argument helper contract it pinned is what made the canonical entry spelling
     * (`m.mapValues { it.value * 2 }`) bind `it` to the KEY: nil arithmetic, or a map of all-nil
     * values, which in Lua IS an empty map.
     */
    @Test
    fun `mapValues destructuring unpacks the single entry record`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>) = m.mapValues { (k, v) -> v * 2 }
            """.trimIndent()
        )
        assertContains(lua, "ktox_mapValues")
        assertContains(lua, "function(__ktox_e)")
        assertFalse(lua.contains("function(k, v)"), "mapValues' callback takes ONE entry:\n$lua")
    }

    // -------------------------------------------------------------------------
    // linkedMapOf constructor
    // -------------------------------------------------------------------------

    @Test
    fun `linkedMapOf emits an ordered ktox_mapOf construction`() {
        val lua = transpileSource(
            """
            fun test(): Map<String, Int> = linkedMapOf("a" to 1, "b" to 2)
            """.trimIndent()
        )
        assertContains(lua, """ktox_mapOf({{"a", 1}, {"b", 2}})""")
        assertFalse(lua.contains("linkedMapOf("), "linkedMapOf must not appear in Lua output")
    }

    // -------------------------------------------------------------------------
    // isNullOrEmpty
    // -------------------------------------------------------------------------

    @Test
    fun `isNullOrEmpty on map emits ktox_isNullOrEmpty`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>?): Boolean = m.isNullOrEmpty()
            """.trimIndent()
        )
        assertContains(lua, "ktox_isNullOrEmpty(m)")
    }

    // -------------------------------------------------------------------------
    // putAll
    // -------------------------------------------------------------------------

    @Test
    fun `putAll emits ktox_putAll`() {
        val lua = transpileSource(
            """
            fun test(m: MutableMap<String, Int>, other: Map<String, Int>) { m.putAll(other) }
            """.trimIndent()
        )
        assertContains(lua, "ktox_putAll(m, other)")
        assertFalse(lua.contains("m:putAll"), "should not use colon syntax")
    }

    // -------------------------------------------------------------------------
    // for ((k, v) in map) – destructuring loop
    // -------------------------------------------------------------------------

    @Test
    fun `for loop with destructuring emits ordered map iteration`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>) { for ((k, v) in m) { println(k) } }
            """.trimIndent()
        )
        // ktox_mpairs walks insertion order and degrades to pairs() for a metatable-less
        // (wire round-tripped) map.
        assertContains(lua, "for k, v in ktox_mpairs(m) do")
        assertFalse(lua.contains("ipairs"), "destructuring for-loop over map must not use ipairs")
    }

    // -------------------------------------------------------------------------
    // key in map / key !in map
    // -------------------------------------------------------------------------

    @Test
    fun `in operator on map asks the map for the key`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Boolean = "alice" in m
            """.trimIndent()
        )
        assertContains(lua, """return ktox_containsKey(m, "alice")""")
    }

    @Test
    fun `not-in operator on map asks the map for the key`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Boolean = "alice" !in m
            """.trimIndent()
        )
        assertContains(lua, """return not ktox_containsKey(m, "alice")""")
    }

    // -------------------------------------------------------------------------
    // minus on map
    // -------------------------------------------------------------------------

    @Test
    fun `minus on map emits ktox_mapMinusKey`() {
        val lua = transpileSource(
            """
            fun test(m: Map<String, Int>): Map<String, Int> = m.minus("alice")
            """.trimIndent()
        )
        assertContains(lua, """ktox_mapMinusKey(m, "alice")""")
    }
    // -------------------------------------------------------------------------
    // Keyed mutators on map (KTOX-ISSUES #54)
    // -------------------------------------------------------------------------

    @Test
    fun `remove on MutableMap-typed parameter emits keyed ktox_removeKey`() {
        val lua = transpileSource(
            """
            fun test(m: MutableMap<String, Int>) {
                m.remove("alice")
            }
            """.trimIndent()
        )
        assertContains(lua, """ktox_removeKey(m, "alice")""")
        assertFalse(lua.contains("""ktox_remove(m,"""), "map remove must NOT use the value-scan helper")
    }

    @Test
    fun `remove on mutableMapOf-initialized local emits keyed ktox_removeKey`() {
        val lua = transpileSource(
            """
            fun test() {
                val m = mutableMapOf("a" to 1)
                m.remove("a")
            }
            """.trimIndent()
        )
        assertContains(lua, """ktox_removeKey(m, "a")""")
    }

    @Test
    fun `remove on MutableList keeps the value-scan helper`() {
        val lua = transpileSource(
            """
            fun test(xs: MutableList<String>) {
                xs.remove("alice")
            }
            """.trimIndent()
        )
        assertContains(lua, """ktox_remove(xs, "alice")""")
    }
    @Test
    fun `remove on mutableMapOf-initialized class property emits keyed ktox_removeKey`() {
        val lua = transpileSource(
            """
            class Timers {
                private val timers = mutableMapOf<String, Int>()

                fun kill(name: String) {
                    timers.remove(name)
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_removeKey(")
        assertFalse(lua.contains("ktox_remove(self"), "map remove must NOT use the value-scan helper")
    }
    @Test
    fun `add on a map-value list via indexed access routes to ktox_add`() {
        // KTOX-ISSUES #55 tail: the map VALUE type (last type argument) is the indexed-access
        // element type, so remappings[k]!!.add(x) must classify as a collection add.
        val lua = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            class Shop {
                private val remappings = mutableMapOf<String, MutableList<String>>()

                fun remap(k: String, v: String) {
                    remappings[k]!!.add(v)
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "ktox_add(")
        // `]:add(` = a raw method CALL on the indexed value (Vec's own `function Vec:add` declaration is fine).
        assertFalse(lua.contains("]:add("), "indexed map-value add must not emit a raw method call:\n$lua")
    }
}
