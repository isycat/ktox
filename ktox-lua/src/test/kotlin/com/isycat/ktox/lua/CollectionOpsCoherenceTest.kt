package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #43 + #31 + #47: collection operations must map on EVERY receiver shape
 * (parameter-typed, property-chain, safe-call) or fail loudly — never emit a nil `:method()`
 * call on a plain Lua table. Set factories must preserve Set semantics. `Map.entries` consumer
 * emission must match the ktox_entries representation.
 */
class CollectionOpsCoherenceTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-collection-coherence-test").toFile()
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
    fun `add on a parameter-typed MutableList maps to the helper`() {
        val lua =
            transpileSource(
                """
                fun push(s: MutableList<String>, x: String) {
                    s.add(x)
                }
                """,
            )
        assertTrue(lua.contains("ktox_add(s, x)"), "param-typed receiver must map:\n$lua")
    }

    @Test
    fun `add on a class property receiver maps to the helper`() {
        val lua =
            transpileSource(
                """
                class Tracker {
                    val items = mutableListOf<String>()

                    fun track(x: String) {
                        items.add(x)
                    }
                }
                """,
            )
        assertTrue(
            lua.contains("ktox_add(self.items, x)"),
            "class-property receiver must map:\n$lua",
        )
    }

    @Test
    fun `remove by value on lists and maps maps to helpers`() {
        val lua =
            transpileSource(
                """
                fun prune(xs: MutableList<String>, m: MutableMap<String, Int>) {
                    xs.remove("a")
                    m.remove("k")
                }
                """,
            )
        assertTrue(lua.contains("ktox_remove(xs, \"a\")"), "list remove must map:\n$lua")
        assertTrue(!lua.contains(":remove("), "no nil :remove() method calls:\n$lua")
    }

    @Test
    fun `map get through a safe-call chain does not emit a method call`() {
        val lua =
            transpileSource(
                """
                class Holder {
                    var flags: MutableMap<String, Boolean>? = null
                }

                fun check(h: Holder, k: String): Boolean? {
                    return h.flags?.get(k)
                }
                """,
            )
        assertTrue(!lua.contains(":get("), "safe-call Map.get must not emit a :get() method:\n$lua")
    }

    @Test
    fun `setOf dedupes - Set semantics are preserved`() {
        val lua =
            transpileSource(
                """
                val TAGS = setOf("a", "b", "a")

                fun has(t: String): Boolean {
                    return TAGS.contains(t)
                }
                """,
            )
        // Whatever the representation, duplicate elements must not survive as plain array
        // entries with no dedup — a dedicated set factory must be involved.
        assertTrue(
            lua.contains("ktox_setOf") || lua.contains("ktox_toSet"),
            "setOf must build through a set-semantics factory:\n$lua",
        )
    }

    @Test
    fun `HashSet and HashMap constructors do not emit nil class ctors`() {
        val lua =
            transpileSource(
                """
                fun make(): Int {
                    val s = HashSet<String>()
                    val m = HashMap<String, Int>()
                    s.add("x")
                    m.put("k", 1)
                    return s.size + m.size
                }
                """,
            )
        assertTrue(!lua.contains("HashSet:new"), "HashSet() must not emit a nil class ctor:\n$lua")
        assertTrue(!lua.contains("HashMap:new"), "HashMap() must not emit a nil class ctor:\n$lua")
    }

    @Test
    fun `Map entries consumers use key-value semantics matching the helper representation`() {
        val lua =
            transpileSource(
                """
                fun expired(timers: MutableMap<String, Float>, now: Float): List<String> {
                    return timers.entries.filter { it.value <= now }.map { it.key }
                }
                """,
            )
        // The transpiler emits `.key`/`.value` property reads on ktox_entries elements — the
        // runtime lib must therefore return {key = k, value = v} RECORDS, not positional pairs
        // (which made every such read nil).
        assertTrue(
            lua.contains("ktox_entries") && lua.contains("it.value") && lua.contains("it.key"),
            "entries consumers read .key/.value:\n$lua",
        )
        val lib =
            checkNotNull(javaClass.classLoader.getResourceAsStream("ktox-lib.lua")) { "ktox-lib.lua resource" }
                .bufferedReader()
                .readText()
        // One record builder now serves EVERY entry-taking map op (entries, mapValues, mapKeys,
        // mapFilterEntry), and it carries both faces — the named fields the emission reads AND
        // [1]/[2], so a `(k, v)` destructured lambda resolves against the same object. The key and
        // the value are the SLOTS opened (a null in a map is the sentinel, and an entry hands the
        // Kotlin value over), which is what rk/rv are.
        assertTrue(
            lib.contains("return setmetatable({key = rk, value = rv, rk, rv}, KtoxEntry)"),
            "ktox_entryRecord must carry key/value AND positional faces:\n" +
                lib.lines().filter { "entryRecord" in it }.joinToString("\n"),
        )
        assertTrue(
            lib.contains("r[n] = ktox_entryRecord(k, v)"),
            "ktox_entries must build its elements with that record builder",
        )
    }

    @Test
    fun `destructuring consumers of entries iterate the MAP, not the record array`() {
        val lua =
            transpileSource(
                """
                fun sum(m: Map<String, Int>): Int {
                    var t = 0
                    for ((k, v) in m.entries) {
                        t += v
                    }
                    m.entries.forEach { (k, v) -> t += v }
                    return t
                }
                """,
            )
        assertTrue(
            lua.contains("for k, v in ktox_mpairs(m) do"),
            "for over .entries must iterate the map itself:\n$lua",
        )
        assertTrue(
            lua.contains("ktox_mapForEach(m,"),
            "entry-routed helpers must receive the map, not ktox_entries(m):\n$lua",
        )
    }
}
