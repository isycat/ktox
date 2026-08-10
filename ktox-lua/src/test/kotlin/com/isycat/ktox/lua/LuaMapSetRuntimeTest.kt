package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The RUNTIME contract of the MAP and SET lowerings END TO END — the Kotlin source is TRANSPILED and
 * the emitted lua is then EXECUTED under LuaJ with ktox-lib.lua loaded, with every expected value
 * produced by calling the REAL Kotlin stdlib in the test JVM.
 *
 * [LuaMapHelperRuntimeTest] pins the HELPERS; this pins that the emitter actually reaches them. Both
 * are needed, because the worst defects on this surface were a correct helper the emitter never
 * called: `map.size` emitted `#(m)` (0 for a string-keyed table — a plain wrong NUMBER, no error) and
 * every iterable op on a direct map receiver was handed the map to a helper walking `for i = 1, #t`,
 * which is zero iterations. `m.forEach { … }` visited nothing, `m.filter { … }` answered an empty
 * LIST where Kotlin answers a 2-entry MAP, `m.toList()` answered 0 pairs. None of them raised.
 */
class LuaMapSetRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-mapset-runtime").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    /** How Kotlin's answer reads once lua has `tostring`ed it. */
    private fun expected(v: Any?): String =
        when (v) {
            null -> "nil"
            is Double -> if (v == Math.floor(v) && !v.isInfinite()) v.toInt().toString() else v.toString()
            else -> v.toString()
        }

    /**
     * Transpiles one zero-argument Kotlin function per case and asserts, under LuaJ, that the emitted
     * lua answers what Kotlin answered. [prelude] carries shared Kotlin declarations.
     */
    private fun assertKotlinParity(
        cases: List<Pair<String, Any?>>,
        prelude: String = "",
    ) {
        val kotlin =
            prelude + "\n" +
                cases.mapIndexed { i, (expr, _) -> "fun case$i() = $expr" }.joinToString("\n\n")
        val lua = transpile(kotlin)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        // `require("ktox-lib")` cannot resolve in this harness — the lib is already loaded above.
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        for ((i, case) in cases.withIndex()) {
            val (expr, kotlinAnswer) = case
            val actual =
                runCatching { globals.load("return tostring(case$i())", "case.lua").call().tojstring() }
                    .getOrElse { "!! ${it.message}" }
            assertEquals(expected(kotlinAnswer), actual, "`$expr` must answer what Kotlin answers\n\n$lua")
        }
    }

    private val m = mapOf("a" to 1, "b" to 2, "c" to 0)
    private val mSrc = """mapOf("a" to 1, "b" to 2, "c" to 0)"""

    @Test
    fun `map size is the entry count at every spelling`() {
        assertKotlinParity(
            listOf(
                // `#(m)` is 0 for a string-keyed table. The wrong NUMBER, with no error — and it was
                // right by accident whenever the keys happened to be 1..n.
                "$mSrc.size" to m.size,
                "emptyMap<String, Int>().size" to emptyMap<String, Int>().size,
                "$mSrc.keys.size" to m.keys.size,
                "$mSrc.values.size" to m.values.size,
                "$mSrc.entries.size" to m.entries.size,
                "$mSrc.count()" to m.count(),
                "$mSrc.isEmpty()" to m.isEmpty(),
                "$mSrc.isNotEmpty()" to m.isNotEmpty(),
                "mapOf(1 to \"x\", 2 to \"y\").size" to mapOf(1 to "x", 2 to "y").size,
            ),
        )
    }

    @Test
    fun `any and none with no predicate answer emptiness`() {
        assertKotlinParity(
            listOf(
                // `for i = 1, #t` never ran on a string-keyed map, so a NON-empty map answered false.
                "$mSrc.any()" to m.any(),
                "emptyMap<String, Int>().any()" to emptyMap<String, Int>().any(),
                "$mSrc.none()" to m.none(),
                // The same missing branch called a NIL fn on a non-empty list.
                "listOf(1, 2).any()" to listOf(1, 2).any(),
                "emptyList<Int>().any()" to emptyList<Int>().any(),
                "listOf(1, 2).none()" to listOf(1, 2).none(),
            ),
        )
    }

    @Test
    fun `every iterable op on a map receiver iterates its entries`() {
        assertKotlinParity(
            listOf(
                // `ktox_forEach(m, fn)` visited nothing at all.
                "sumViaForEach()" to m.entries.sumOf { it.value },
                "sumViaForIn()" to m.entries.sumOf { it.value },
                // Kotlin's Map.filter answers a MAP — an empty LIST is the wrong SHAPE, not just
                // the wrong content.
                "$mSrc.filter { it.value > 0 }.size" to m.filter { it.value > 0 }.size,
                """$mSrc.filter { it.value > 0 }["a"]""" to m.filter { it.value > 0 }["a"],
                """$mSrc.filter { it.value > 0 }["c"]""" to m.filter { it.value > 0 }["c"],
                "$mSrc.filterNot { it.value > 0 }.size" to m.filterNot { it.value > 0 }.size,
                // These answer LISTS in Kotlin.
                """$mSrc.map { it.key }.sorted().joinToString(",")""" to
                    m.map { it.key }.sorted().joinToString(","),
                "$mSrc.mapNotNull { if (it.value > 0) it.key else null }.size" to
                    m.mapNotNull { if (it.value > 0) it.key else null }.size,
                "$mSrc.toList().size" to m.toList().size,
                "$mSrc.maxByOrNull { it.value }?.key" to m.maxByOrNull { it.value }?.key,
                "$mSrc.minByOrNull { it.value }?.key" to m.minByOrNull { it.value }?.key,
                "$mSrc.count { it.value > 0 }" to m.count { it.value > 0 },
                "$mSrc.any { it.value > 1 }" to m.any { it.value > 1 },
                "$mSrc.all { it.value >= 0 }" to m.all { it.value >= 0 },
                "$mSrc.none { it.value > 9 }" to m.none { it.value > 9 },
                "$mSrc.entries.sumOf { it.value }" to m.entries.sumOf { it.value },
                "$mSrc.sumOf { it.value }" to m.entries.sumOf { it.value },
                // The empty receiver.
                "emptyMap<String, Int>().map { it.key }.size" to emptyMap<String, Int>().map { it.key }.size,
                "emptyMap<String, Int>().maxByOrNull { it.value }?.key" to
                    emptyMap<String, Int>().maxByOrNull { it.value }?.key,
            ),
            prelude =
                """
                fun sumViaForEach(): Int {
                    var n = 0
                    $mSrc.forEach { e -> n += e.value }
                    return n
                }

                fun sumViaForIn(): Int {
                    var n = 0
                    for (e in $mSrc) { n += e.value }
                    return n
                }
                """.trimIndent(),
        )
    }

    @Test
    fun `mapValues and mapKeys take an entry, both spellings`() {
        assertKotlinParity(
            listOf(
                // `it` bound to the KEY, so `it.value` was nil: nil arithmetic, or a map of all-nil
                // values — which in Lua IS an empty map, the silent shape.
                """$mSrc.mapValues { it.value * 2 }["a"]""" to m.mapValues { it.value * 2 }["a"],
                """$mSrc.mapValues { it.value }["c"]""" to m.mapValues { it.value }["c"],
                "$mSrc.mapValues { it.value * 2 }.size" to m.mapValues { it.value * 2 }.size,
                """$mSrc.mapKeys { it.key + "!" }["a!"]""" to m.mapKeys { it.key + "!" }["a!"],
                // The destructured spellings must keep working against the SAME record.
                """$mSrc.mapValues { (_, v) -> v * 2 }["b"]""" to m.mapValues { (_, v) -> v * 2 }["b"],
                """$mSrc.mapKeys { (k, _) -> k + "?" }["c?"]""" to m.mapKeys { (k, _) -> k + "?" }["c?"],
                // The single most common real shape, which died on nil arithmetic.
                "groupThenSize()" to listOf(1, 1, 2).groupBy { it }.mapValues { it.value.size }[1],
            ),
            prelude = "fun groupThenSize() = listOf(1, 1, 2).groupBy { it }.mapValues { it.value.size }[1]",
        )
    }

    @Test
    fun `map algebra selects the overload the operand's type names`() {
        assertKotlinParity(
            listOf(
                // `ktox_mapPlus` read a LIST of pairs as one Pair keyed by the TABLE `{"y", 8}`.
                """($mSrc + listOf("y" to 8, "z" to 9))["z"]""" to (m + listOf("y" to 8, "z" to 9))["z"],
                """($mSrc + listOf("y" to 8, "z" to 9))["y"]""" to (m + listOf("y" to 8, "z" to 9))["y"],
                """($mSrc + listOf("y" to 8, "z" to 9)).size""" to (m + listOf("y" to 8, "z" to 9)).size,
                """($mSrc + ("z" to 9))["z"]""" to (m + ("z" to 9))["z"],
                // `k ~= elem` against a TABLE never matched, so the whole map came back.
                """($mSrc - listOf("a", "b"))["a"]""" to (m - listOf("a", "b"))["a"],
                """($mSrc - listOf("a", "b")).size""" to (m - listOf("a", "b")).size,
                """($mSrc - "a")["a"]""" to (m - "a")["a"],
                """($mSrc - "a").size""" to (m - "a").size,
            ),
        )
    }

    @Test
    fun `a List of Pairs converts to a map keyed by its first components`() {
        val ps = listOf("a" to 1, "b" to 2)
        assertKotlinParity(
            listOf(
                // The shallow `pairs()` copy produced {[1]={"a",1}, …} — every key lookup nil.
                """listOf("a" to 1, "b" to 2).toMap()["a"]""" to ps.toMap()["a"],
                """listOf("a" to 1, "b" to 2).toMap().size""" to ps.toMap().size,
                """listOf("a" to 1, "a" to 2).toMap()["a"]""" to listOf("a" to 1, "a" to 2).toMap()["a"],
                "emptyList<Pair<String, Int>>().toMap().size" to emptyList<Pair<String, Int>>().toMap().size,
                // A MAP receiver keeps the copy, and the copy is INDEPENDENT.
                "$mSrc.toMap().size" to m.toMap().size,
                "$mSrc.toMutableMap().size" to m.toMutableMap().size,
                "copyIsIndependent()" to 1,
            ),
            prelude =
                """
                fun copyIsIndependent(): Int {
                    val src = mutableMapOf("a" to 1)
                    val copy = src.toMutableMap()
                    copy["a"] = 9
                    return src.getValue("a")
                }
                """.trimIndent(),
        )
    }

    @Test
    fun `a mutable map's writes reach the map the caller holds`() {
        assertKotlinParity(
            listOf(
                // The rebinding form (`m = ktox_mapPlus(m, pair)`) is invisible to the caller.
                "plusAssignReachesTheCaller()" to 9,
                "minusAssignReachesTheCaller()" to null,
                "plusAssignMapReachesTheCaller()" to 2,
                "minusAssignKeysReachesTheCaller()" to 0,
            ),
            prelude =
                """
                fun fill(t: MutableMap<String, Int>) { t += ("z" to 9) }
                fun plusAssignReachesTheCaller(): Int? {
                    val t = mutableMapOf<String, Int>()
                    fill(t)
                    return t["z"]
                }

                fun drop(t: MutableMap<String, Int>) { t -= "a" }
                fun minusAssignReachesTheCaller(): Int? {
                    val t = mutableMapOf("a" to 1)
                    drop(t)
                    return t["a"]
                }

                fun merge(t: MutableMap<String, Int>) { t += mapOf("y" to 8, "z" to 9) }
                fun plusAssignMapReachesTheCaller(): Int {
                    val t = mutableMapOf<String, Int>()
                    merge(t)
                    return t.size
                }

                fun dropAll(t: MutableMap<String, Int>) { t -= listOf("a", "b") }
                fun minusAssignKeysReachesTheCaller(): Int {
                    val t = mutableMapOf("a" to 1, "b" to 2)
                    dropAll(t)
                    return t.size
                }
                """.trimIndent(),
        )
    }

    @Test
    fun `Triple's third component is not silently dropped`() {
        assertKotlinParity(
            listOf(
                // `t.third` emitted a verbatim field read on a `{1, 2, 3}` table — nil, no error,
                // while `first`/`second` resolved. Two of three components working is the shape of
                // defect that survives review.
                "Triple(1, 2, 3).third" to Triple(1, 2, 3).third,
                "Triple(1, 2, 3).second" to Triple(1, 2, 3).second,
                "Triple(1, 2, 3).first" to Triple(1, 2, 3).first,
                // `Triple:new(…)` indexed a class that exists in no lua runtime.
                "Triple(1, 2, 3).toList().size" to Triple(1, 2, 3).toList().size,
                "Pair(1, 2).second" to Pair(1, 2).second,
                "Pair(second = 2, first = 1).first" to Pair(second = 2, first = 1).first,
                "(1 to 2).component1()" to (1 to 2).component1(),
                "Triple(1, 2, 3).component3()" to Triple(1, 2, 3).component3(),
                "$mSrc.entries.first().component2()" to m.entries.first().component2(),
            ),
        )
    }

    @Test
    fun `Set algebra answers a deduped Set`() {
        val a = setOf(1, 2)
        val b = setOf(2, 3)
        assertKotlinParity(
            listOf(
                // `union(a, b)` was a nil global; a plain concat answers 4 where Kotlin answers 3.
                "(setOf(1, 2) union setOf(2, 3)).size" to (a union b).size,
                """(setOf(1, 2) union setOf(2, 3)).joinToString(",")""" to (a union b).joinToString(","),
                """(setOf(1, 2) intersect setOf(2, 3)).joinToString(",")""" to (a intersect b).joinToString(","),
                """(setOf(1, 2) subtract setOf(2, 3)).joinToString(",")""" to (a subtract b).joinToString(","),
                "setOf(1, 2, 3).containsAll(listOf(1, 3))" to setOf(1, 2, 3).containsAll(listOf(1, 3)),
                "setOf(1, 2, 3).containsAll(listOf(1, 9))" to setOf(1, 2, 3).containsAll(listOf(1, 9)),
            ),
        )
    }

    @Test
    fun `a mutable set's compound assignment mutates in place and dedupes`() {
        assertKotlinParity(
            listOf(
                // `s = ktox_plusAssign(s, x)` REPLACED the local, so a set reached through a
                // parameter, a field or a closure never saw the change — and the helper appended
                // without dedupe, so `s += 1` on a set already holding 1 grew it to 2.
                "plusAssignReachesTheCaller()" to 2,
                "plusAssignDedupes()" to 1,
                "minusAssignReachesTheCaller()" to 0,
            ),
            prelude =
                """
                fun grow(s: MutableSet<Int>) { s += 2 }
                fun plusAssignReachesTheCaller(): Int {
                    val s = mutableSetOf(1)
                    grow(s)
                    return s.size
                }

                fun regrow(s: MutableSet<Int>) { s += 1 }
                fun plusAssignDedupes(): Int {
                    val s = mutableSetOf(1)
                    regrow(s)
                    return s.size
                }

                fun shrink(s: MutableSet<Int>) { s -= 1 }
                fun minusAssignReachesTheCaller(): Int {
                    val s = mutableSetOf(1)
                    shrink(s)
                    return s.size
                }
                """.trimIndent(),
        )
    }
}
