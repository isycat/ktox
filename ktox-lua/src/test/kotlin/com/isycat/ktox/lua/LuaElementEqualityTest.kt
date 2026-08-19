package com.isycat.ktox.lua

import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A collection compares its ELEMENTS and a map its KEYS the way Kotlin does — the lua half of the
 * core comparer gates ([com.isycat.ktox.core.resolveElementComparerClass] and friends), mirroring
 * the JS half's JsElementEqualityTest probe for probe.
 *
 * EXECUTED, because every wrong answer here is a plausible one: a lua table KEY is raw identity
 * and never consults `__eq`, so a map keyed on records read nil for a key it holds, `distinctBy`
 * kept every copy, and set algebra deduped nothing. The WIRE face is tested separately below with
 * metatable-less tables — pocket2's snapshots — where even a constructed pair's `__eq` cannot
 * fire, so only the PASSED comparer can answer.
 */
class LuaElementEqualityTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-element-equality").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun loadGlobals(source: String): org.luaj.vm2.Globals {
        val globals = JsePlatform.standardGlobals()
        globals.load(transpile(source), "@Test.lua").call()
        return globals
    }

    private fun probe(source: String): String = loadGlobals(source).get("probe").call().tojstring()

    /** A metatable-less record table — the shape a pocket2 wire snapshot arrives in. */
    private fun wireRecord(a: Int): LuaTable = LuaTable().apply { set("a", LuaValue.valueOf(a)) }

    // ------------------------------------------------------------------
    // Set semantics that are wrong even for SCALARS — comparer-independent.
    // ------------------------------------------------------------------

    @Test
    fun `mutable set addAll never double-inserts scalars`() {
        assertEquals(
            "2",
            probe(
                """
                fun probe(): String {
                    val s = mutableSetOf<Int>()
                    s.add(1)
                    s.addAll(listOf(1, 2))
                    return s.size.toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `mutable set plus-assign of a collection never double-inserts scalars`() {
        assertEquals(
            "2",
            probe(
                """
                fun probe(): String {
                    val s = mutableSetOf(1)
                    s += listOf(1, 2)
                    return s.size.toString()
                }
                """,
            ),
        )
    }

    @Test
    fun `set plus keeps set semantics for scalars`() {
        assertEquals(
            "1/2",
            probe(
                """
                fun probe(): String {
                    val plusElement = (setOf(1) + 1).size
                    val plusAll = (setOf(1) + listOf(1, 2)).size
                    return "${'$'}plusElement/${'$'}plusAll"
                }
                """,
            ),
        )
    }

    // ------------------------------------------------------------------
    // The JsElementEqualityTest mirror, probe for probe.
    // ------------------------------------------------------------------

    @Test
    fun `contains finds an equal instance`() {
        assertEquals(
            "true",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2)).contains(P(1)).toString()
                """,
            ),
        )
    }

    @Test
    fun `contains still answers false for a value not held`() {
        assertEquals(
            "false",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2)).contains(P(3)).toString()
                """,
            ),
        )
    }

    @Test
    fun `the in operator agrees with contains`() {
        assertEquals(
            "true",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String = (P(1) in listOf(P(1))).toString()
                """,
            ),
        )
    }

    @Test
    fun `indexOf finds the first equal instance`() {
        assertEquals(
            "0",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2), P(1)).indexOf(P(1)).toString()
                """,
            ),
        )
    }

    @Test
    fun `lastIndexOf finds the last`() {
        assertEquals(
            "2",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(2), P(1)).lastIndexOf(P(1)).toString()
                """,
            ),
        )
    }

    @Test
    fun `distinct collapses equal instances`() {
        assertEquals(
            "2",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String = listOf(P(1), P(1), P(2)).distinct().size.toString()
                """,
            ),
        )
    }

    @Test
    fun `a class with no declared equality keeps identity, as Kotlin does`() {
        assertEquals(
            "false",
            probe(
                """
                class Handle(val a: Int)

                fun probe(): String = listOf(Handle(1)).contains(Handle(1)).toString()
                """,
            ),
        )
    }

    @Test
    fun `a list of scalars is unaffected`() {
        assertEquals(
            "true/2",
            probe(
                """
                fun probe(): String =
                    listOf(1, 2).contains(2).toString() + "/" + listOf(1, 1, 2).distinct().size.toString()
                """,
            ),
        )
    }

    @Test
    fun `a set collapses equal instances at construction`() {
        assertEquals(
            "2/1/1",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val literal = setOf(P(1), P(1), P(2)).size
                    val converted = listOf(P(1), P(1)).toSet().size
                    val copied = HashSet(listOf(P(1), P(1))).size
                    return "${'$'}literal/${'$'}converted/${'$'}copied"
                }
                """,
            ),
        )
    }

    @Test
    fun `set membership finds an equal instance in both spellings`() {
        assertEquals(
            "true/true/false",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val s = setOf(P(1), P(2))
                    return "${'$'}{s.contains(P(1))}/${'$'}{P(2) in s}/${'$'}{P(3) in s}"
                }
                """,
            ),
        )
    }

    @Test
    fun `a map keyed on records reads and merges as one entry`() {
        assertEquals(
            "x/true/1/y",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val read = mapOf(P(1) to "x")[P(1)]
                    val hasKey = mapOf(P(1) to "x").containsKey(P(1))
                    val merged = mapOf(P(1) to "x", P(1) to "y")
                    return "${'$'}read/${'$'}hasKey/${'$'}{merged.size}/${'$'}{merged[P(1)]}"
                }
                """,
            ),
        )
    }

    @Test
    fun `an indexed write lands on the existing structural key`() {
        assertEquals(
            "1:2",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val m = mutableMapOf<P, Int>()
                    m[P(1)] = 1
                    m[P(1)] = 2
                    return "${'$'}{m.size}:${'$'}{m[P(1)]}"
                }
                """,
            ),
        )
    }

    @Test
    fun `map member contracts answer the previous value for a structural key`() {
        assertEquals(
            "1/2/2/2/0",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val m = mutableMapOf(P(1) to 1)
                    val put = m.put(P(1), 2)
                    val absent = m.putIfAbsent(P(1), 3)
                    val cached = m.getOrPut(P(1)) { 9 }
                    val removed = m.remove(P(1))
                    return "${'$'}put/${'$'}absent/${'$'}cached/${'$'}removed/${'$'}{m.size}"
                }
                """,
            ),
        )
    }

    @Test
    fun `map lookups with defaults find the structural key`() {
        assertEquals(
            "7/7/7/threw",
            probe(
                """
                data class P(val a: Int)

                fun missing(m: Map<P, Int>): String {
                    try {
                        return m.getValue(P(2)).toString()
                    } catch (e: Exception) {
                        return "threw"
                    }
                }

                fun probe(): String {
                    val m = mapOf(P(1) to 7)
                    val orDefault = m.getOrDefault(P(1), 0)
                    val orElse = m.getOrElse(P(1)) { 0 }
                    val value = m.getValue(P(1))
                    return "${'$'}orDefault/${'$'}orElse/${'$'}value/${'$'}{missing(m)}"
                }
                """,
            ),
        )
    }

    @Test
    fun `builders collapse structural keys`() {
        assertEquals(
            "2/2/1/1/y",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val grouped = listOf(P(1), P(1), P(2)).groupBy { it }
                    val associated = listOf("a", "b").associateBy { P(it.length) }
                    val paired = listOf(P(1) to "x", P(1) to "y").toMap()
                    return "${'$'}{grouped.size}/${'$'}{grouped[P(1)]?.size}/${'$'}{associated.size}/" +
                        "${'$'}{paired.size}/${'$'}{paired[P(1)]}"
                }
                """,
            ),
        )
    }

    @Test
    fun `set algebra compares by value in both spellings`() {
        assertEquals(
            "1/1/1/1",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val dotted = listOf(P(1), P(2)).intersect(listOf(P(2), P(3))).size
                    val infixed = (setOf(P(1), P(2)) intersect setOf(P(2), P(3))).size
                    val united = (setOf(P(1)) union setOf(P(1))).size
                    val subtracted = (setOf(P(1), P(2)) subtract setOf(P(2))).size
                    return "${'$'}dotted/${'$'}infixed/${'$'}united/${'$'}subtracted"
                }
                """,
            ),
        )
    }

    @Test
    fun `set plus and minus operators compare by value`() {
        assertEquals(
            "1/1/0",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val plus = (setOf(P(1)) + P(1)).size
                    val minus = (setOf(P(1), P(2)) - P(1)).size
                    val listMinus = (listOf(P(1)) - listOf(P(1))).size
                    return "${'$'}plus/${'$'}minus/${'$'}listMinus"
                }
                """,
            ),
        )
    }

    @Test
    fun `mutable set augmented assignment dedupes and deletes by value`() {
        assertEquals(
            "1/0",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val s = mutableSetOf(P(1))
                    s += P(1)
                    val afterAdd = s.size
                    s -= P(1)
                    return "${'$'}afterAdd/${'$'}{s.size}"
                }
                """,
            ),
        )
    }

    @Test
    fun `mutable map augmented assignment lands on the structural key`() {
        assertEquals(
            "1:2/0",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val m = mutableMapOf(P(1) to 1)
                    m += P(1) to 2
                    val merged = "${'$'}{m.size}:${'$'}{m[P(1)]}"
                    m -= P(1)
                    return "${'$'}merged/${'$'}{m.size}"
                }
                """,
            ),
        )
    }

    @Test
    fun `mutable set add answers Kotlin's Boolean and never double-inserts`() {
        assertEquals(
            "true/false/true/2",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val s = mutableSetOf<P>()
                    val first = s.add(P(1))
                    val second = s.add(P(1))
                    val bulk = s.addAll(listOf(P(1), P(2)))
                    return "${'$'}first/${'$'}second/${'$'}bulk/${'$'}{s.size}"
                }
                """,
            ),
        )
    }

    @Test
    fun `set removals find the equal member`() {
        assertEquals(
            "true/true/true/0",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val s = mutableSetOf(P(1), P(2), P(3))
                    val removed = s.remove(P(1))
                    val removedAll = s.removeAll(listOf(P(2)))
                    val retained = s.retainAll(listOf(P(9)))
                    return "${'$'}removed/${'$'}removedAll/${'$'}retained/${'$'}{s.size}"
                }
                """,
            ),
        )
    }

    @Test
    fun `containsAll finds equal instances on both container shapes`() {
        assertEquals(
            "true/false",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val list = listOf(P(1), P(2)).containsAll(listOf(P(1)))
                    val set = setOf(P(1), P(2)).containsAll(listOf(P(2), P(9)))
                    return "${'$'}list/${'$'}set"
                }
                """,
            ),
        )
    }

    @Test
    fun `distinctBy collapses structural selector keys`() {
        assertEquals(
            "2",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String = listOf("a", "b", "cc").distinctBy { P(it.length) }.size.toString()
                """,
            ),
        )
    }

    @Test
    fun `when-in matches by value and a Set range does not throw`() {
        assertEquals(
            "hit/hit/miss",
            probe(
                """
                data class P(val a: Int)

                fun list(p: P): String = when (p) { in listOf(P(1)) -> "hit"; else -> "miss" }

                fun set(p: P): String = when (p) { in setOf(P(2)) -> "hit"; else -> "miss" }

                fun probe(): String = list(P(1)) + "/" + set(P(2)) + "/" + set(P(3))
                """,
            ),
        )
    }

    @Test
    fun `collection equality sees record members inside sets and maps`() {
        assertEquals(
            "true/true/false",
            probe(
                """
                data class P(val a: Int)

                fun probe(): String {
                    val sets = setOf(P(1)) == setOf(P(1))
                    val maps = mapOf(P(1) to "x") == mapOf(P(1) to "x")
                    val differs = setOf(P(1)) == setOf(P(2))
                    return "${'$'}sets/${'$'}maps/${'$'}differs"
                }
                """,
            ),
        )
    }

    @Test
    fun `a class with no declared equality keeps identity through set and map paths`() {
        assertEquals(
            "2/false/true",
            probe(
                """
                class Handle(val a: Int)

                fun probe(): String {
                    val setSize = setOf(Handle(1), Handle(1)).size
                    val contains = Handle(2) in setOf(Handle(2))
                    val mapMiss = mapOf(Handle(1) to "x")[Handle(1)] == null
                    return "${'$'}setSize/${'$'}contains/${'$'}mapMiss"
                }
                """,
            ),
        )
    }

    @Test
    fun `scalar-keyed sets and maps are unaffected`() {
        assertEquals(
            "2/true/1/2",
            probe(
                """
                fun probe(): String {
                    val s = setOf(1, 1, 2)
                    val m = mutableMapOf("a" to 1)
                    m["a"] = 2
                    return "${'$'}{s.size}/${'$'}{2 in s}/${'$'}{m.size}/${'$'}{m["a"]}"
                }
                """,
            ),
        )
    }

    @Test
    fun `nested-collection elements compare by content`() {
        assertEquals(
            "true/true",
            probe(
                """
                fun probe(): String {
                    val lists = listOf(listOf(1)).contains(listOf(1))
                    val sets = listOf(setOf(1, 2)).contains(setOf(2, 1))
                    return "${'$'}lists/${'$'}sets"
                }
                """,
            ),
        )
    }

    // ------------------------------------------------------------------
    // The WIRE face, lua-only: the probe functions are handed metatable-less
    // tables — pocket2's snapshot shape — so the emitted `__eq` cannot fire and
    // only the PASSED comparer can answer. The JS suite never needed these:
    // plain JS objects were only ever reachable through the static-type gates.
    // ------------------------------------------------------------------

    private val wireSource =
        """
        data class P(val a: Int)

        fun wireContains(p: P): String = listOf(P(1), P(2)).contains(p).toString()

        fun wireIn(p: P): String = (p in setOf(P(1))).toString()

        fun wireWhen(p: P): String = when (p) { in listOf(P(1)) -> "hit"; else -> "miss" }

        fun wireDistinct(ps: List<P>): String = ps.distinct().size.toString()

        fun wireMinus(ps: List<P>): String = (listOf(P(1), P(2)) - ps).size.toString()

        fun wireMapRead(p: P): String = mapOf(P(1) to "x")[p] ?: "absent"
        """

    @Test
    fun `a wire record is found by contains, in and when-in`() {
        val globals = loadGlobals(wireSource)
        assertEquals("true", globals.get("wireContains").call(wireRecord(1)).tojstring())
        assertEquals("false", globals.get("wireContains").call(wireRecord(3)).tojstring())
        assertEquals("true", globals.get("wireIn").call(wireRecord(1)).tojstring())
        assertEquals("hit", globals.get("wireWhen").call(wireRecord(1)).tojstring())
        assertEquals("miss", globals.get("wireWhen").call(wireRecord(2)).tojstring())
    }

    @Test
    fun `two wire copies collapse under distinct and subtract under minus`() {
        val globals = loadGlobals(wireSource)
        val twoCopies =
            LuaTable().apply {
                set(1, wireRecord(1))
                set(2, wireRecord(1))
            }
        assertEquals("1", globals.get("wireDistinct").call(twoCopies).tojstring())
        val minusArg = LuaTable().apply { set(1, wireRecord(1)) }
        assertEquals("1", globals.get("wireMinus").call(minusArg).tojstring())
    }

    @Test
    fun `a map read finds the structural key a wire record spells`() {
        val globals = loadGlobals(wireSource)
        assertEquals("x", globals.get("wireMapRead").call(wireRecord(1)).tojstring())
        assertEquals("absent", globals.get("wireMapRead").call(wireRecord(9)).tojstring())
    }

    // ------------------------------------------------------------------
    // Emission: gated sites render the comparer as the TRAILING argument;
    // ungated sites (scalars, identity classes) render WITHOUT it — the
    // negative is what protects Kotlin's identity contract.
    // ------------------------------------------------------------------

    @Test
    fun `a gated site renders the class comparer as the trailing argument`() {
        val lua =
            transpile(
                """
                data class P(val a: Int)

                fun probe(): Boolean = listOf(P(1)).contains(P(1))
                """,
            )
        assertTrue("expected the gated hasBy route:\n$lua") { "ktox_hasBy(" in lua }
        assertTrue("expected the class comparer argument:\n$lua") { "P.__ktox_eq" in lua }
    }

    @Test
    fun `a nested-collection element hands the runtime deep comparer`() {
        val lua =
            transpile(
                """
                fun probe(): Boolean = listOf(listOf(1)).contains(listOf(1))
                """,
            )
        assertTrue("expected the deep-equality comparer:\n$lua") { "ktox_hasBy(" in lua && "ktox_deepEquals" in lua }
    }

    @Test
    fun `scalar and identity-class sites stay comparer-free`() {
        val scalars =
            transpile(
                """
                fun probe(): String {
                    val c = listOf(1, 2).contains(2)
                    val d = listOf(1, 1).distinct().size
                    val m = mapOf("a" to 1).containsKey("a")
                    return "${'$'}c/${'$'}d/${'$'}m"
                }
                """,
            )
        assertFalse("scalar sites must not carry a comparer:\n$scalars") { "__ktox_eq" in scalars }
        assertFalse("scalar contains stays on ktox_contains:\n$scalars") { "ktox_hasBy" in scalars }
        val identity =
            transpile(
                """
                class Handle(val a: Int)

                fun probe(): Boolean = listOf(Handle(1)).contains(Handle(1))
                """,
            )
        assertFalse("an identity class must not gate:\n$identity") { "__ktox_eq" in identity }
    }

    @Test
    fun `a gated map member renders the key comparer and a scalar one does not`() {
        val gated =
            transpile(
                """
                data class P(val a: Int)

                fun probe(): Int? = mapOf(P(1) to 7)[P(1)]
                """,
            )
        assertTrue("expected the keyed read through ktox_get:\n$gated") { "ktox_get(" in gated }
        assertTrue("expected the key comparer argument:\n$gated") { "P.__ktox_eq" in gated }
        val scalar =
            transpile(
                """
                fun probe(): Int? = mapOf("a" to 7)["a"]
                """,
            )
        assertFalse("a scalar map read stays a raw index:\n$scalar") { "__ktox_eq" in scalar }
    }
}
