package com.isycat.ktox.lua

import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * THE member-surface guarantee for the MAP surface: a Kotlin Map/MutableMap/Map.Entry member is
 * either LOWERED or REJECTED — never emitted verbatim as a colon call on a plain lua table.
 *
 * The standing guard for lists ([CollectionMemberSurfaceTest]) tested `ITERABLE_FUNCTIONS +
 * MUTABLE_COLLECTION_MEMBERS`, so there was no reject-set for the read-only Map surface at all:
 * `m.toMutableMap()`, `m.withDefault { … }`, `e.component1()` and `m.iterator()` each loaded clean
 * and were a nil method the first time they ran. That is pocket2 KTOX-ISSUES #234's mechanism, one
 * type over — which is why the reject-set ([KotlinMetadata.MAP_MEMBERS]) and this guard land
 * together.
 *
 * A second guarantee lives here too, and it is the quieter one: an op on a map receiver must
 * ITERATE THE MAP. A lua map lives in a table's HASH part, so handing it to a helper that walks
 * `for i = 1, #t` runs the loop zero times — no error, just an empty answer.
 */
class LuaMapMemberSurfaceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-map-surface").toFile()

    private fun transpile(body: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file =
                File(tempDir, "Test.kt").apply {
                    writeText(
                        """
                        fun probe(m: MutableMap<String, Int>, ro: Map<String, Int>) {
                            $body
                        }
                        """.trimIndent(),
                    )
                }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    /** Every Map/MutableMap/Map.Entry member reachable from ordinary source. */
    private val calls: List<Pair<String, String>> =
        listOf(
            "get" to "val r = ro.get(\"a\")",
            "getValue" to "val r = ro.getValue(\"a\")",
            "getOrElse" to "val r = ro.getOrElse(\"a\") { 0 }",
            "getOrDefault" to "val r = ro.getOrDefault(\"a\", 0)",
            "getOrPut" to "val r = m.getOrPut(\"a\") { 0 }",
            "containsKey" to "val r = ro.containsKey(\"a\")",
            "containsValue" to "val r = ro.containsValue(1)",
            "isEmpty" to "val r = ro.isEmpty()",
            "isNotEmpty" to "val r = ro.isNotEmpty()",
            "put" to "m.put(\"a\", 1)",
            "putAll" to "m.putAll(ro)",
            "remove" to "m.remove(\"a\")",
            "clear" to "m.clear()",
            "toMap" to "val r = ro.toMap()",
            "toMutableMap" to "val r = ro.toMutableMap()",
            "mapValues" to "val r = ro.mapValues { it.value + 1 }",
            "mapKeys" to "val r = ro.mapKeys { it.key }",
            "filterKeys" to "val r = ro.filterKeys { k -> k != \"\" }",
            "filterValues" to "val r = ro.filterValues { v -> v > 0 }",
            "filter" to "val r = ro.filter { it.value > 0 }",
            "filterNot" to "val r = ro.filterNot { it.value > 0 }",
            "map" to "val r = ro.map { it.key }",
            "mapNotNull" to "val r = ro.mapNotNull { it.key }",
            "flatMap" to "val r = ro.flatMap { listOf(it.key) }",
            "forEach" to "ro.forEach { e -> println(e.value) }",
            "any" to "val r = ro.any { it.value > 0 }",
            "all" to "val r = ro.all { it.value > 0 }",
            "none" to "val r = ro.none { it.value > 0 }",
            "count" to "val r = ro.count { it.value > 0 }",
            "toList" to "val r = ro.toList()",
            "maxByOrNull" to "val r = ro.maxByOrNull { it.value }",
            "minByOrNull" to "val r = ro.minByOrNull { it.value }",
            "withDefault" to "val r = ro.withDefault { 0 }",
            "iterator" to "val r = ro.iterator()",
            "component1" to "val r = ro.entries.first().component1()",
            "component2" to "val r = ro.entries.first().component2()",
        )

    @Test
    fun `no map member is emitted verbatim onto a lua table`() {
        val verbatim = mutableListOf<String>()
        val lowered = mutableListOf<String>()
        val rejected = mutableListOf<String>()
        for ((member, body) in calls) {
            try {
                val lua = transpile(body)
                // A colon call is the ONLY shape that lands a bare name on a plain table.
                val colonCall = Regex(""":\s*$member\(""").containsMatchIn(lua)
                if (colonCall) {
                    verbatim += "$member -> ${Regex("""[^\n]*:$member\([^\n]*""").find(lua)?.value?.trim()}"
                } else {
                    lowered += member
                }
            } catch (e: KtoxUnsupportedException) {
                // A rejection must NAME the member — a message that cannot be acted on is the
                // `Failed to transpile View.kt: null` of #220 all over again.
                assertTrue(
                    member in e.message.orEmpty(),
                    "the rejection of '$member' must name it: ${e.message}",
                )
                rejected += member
            }
        }
        assertTrue(
            verbatim.isEmpty(),
            "these reached a lua table verbatim and are a nil method at first use — lower them or " +
                "reject them by name:\n" + verbatim.joinToString("\n") { "  $it" },
        )
        // Not a vacuous pass: the table must actually exercise both outcomes.
        assertTrue(lowered.isNotEmpty() && rejected.isNotEmpty(), "expected both lowered and rejected members")
    }

    @Test
    fun `withDefault is rejected by name, not half-lowered`() {
        // `withDefault` needs a defaulting wrapper with an __index metamethod, which lua has no
        // representation for here. A build failure for a rare idiom is strictly better than a nil
        // method in a shipped Dota build.
        val body = "val r = ro.withDefault { 0 }"
        val thrown = runCatching { transpile(body) }.exceptionOrNull() as? KtoxUnsupportedException
        assertTrue(thrown != null, "`$body` must fail the build rather than emit a nil method")
    }

    @Test
    fun `iterator on a map is the map's own iterator`() {
        // `m.iterator()` walks the ENTRIES, and its `remove` reaches the map: the runtime's map iterator, not the
        // list iterator over an entry snapshot (which `remove` would only shorten).
        val lua = transpile("val r = ro.iterator()")
        assertTrue("ktox_mapIterator(ro)" in lua, "`ro.iterator()` must be the map's own iterator:\n$lua")
    }

    @Test
    fun `every op on a map receiver iterates its ENTRIES, not its empty array part`() {
        // The defect this pins: `ktox_forEach(m, fn)` walks `for i = 1, #t`, which is ZERO
        // iterations for a string-keyed table. The program answered empty and raised nothing.
        val entryIterating =
            mapOf(
                "ro.forEach { e -> println(e.value) }" to "ktox_forEach",
                "val r = ro.map { it.key }" to "ktox_map",
                "val r = ro.mapNotNull { it.key }" to "ktox_mapNotNull",
                "val r = ro.maxByOrNull { it.value }" to "ktox_maxByOrNull",
                "val r = ro.minByOrNull { it.value }" to "ktox_minByOrNull",
                "val r = ro.count { it.value > 0 }" to "ktox_count",
                "val r = ro.any { it.value > 0 }" to "ktox_any",
                "val r = ro.sumOf { it.value }" to "ktox_sumOf",
                "val r = ro.sortedBy { it.value }" to "ktox_sortedBy",
            )
        for ((body, helper) in entryIterating) {
            val lua = transpile(body)
            assertTrue(
                "$helper(ktox_entries(ro)" in lua,
                "`$body` must hand $helper the ENTRY ARRAY, not the map:\n$lua",
            )
        }
        // `toList()` answers the entries as Pairs (`List<Pair<K, V>>`), not as the entry records.
        val toList = transpile("val r = ro.toList()")
        assertTrue("ktox_mapToPairs(ro)" in toList, "`ro.toList()` must answer the map's Pairs:\n$toList")
    }

    @Test
    fun `map-shaped results stay maps`() {
        // Kotlin's Map.filter answers a MAP, so it may not take the entry-ARRAY route (that yields
        // a LIST, and the caller indexes by key).
        val filtered = transpile("val r = ro.filter { it.value > 0 }")
        assertTrue("ktox_mapFilterEntry(ro" in filtered, "filter on a map answers a map:\n$filtered")
        val filteredNot = transpile("val r = ro.filterNot { it.value > 0 }")
        assertTrue("ktox_mapFilterNotEntry(ro" in filteredNot, "and so does filterNot:\n$filteredNot")
        // The destructured spelling keeps its (k, v) helper.
        val destructured = transpile("val r = ro.filter { (_, v) -> v > 0 }")
        assertTrue("ktox_mapFilter(ro" in destructured, "the (k, v) route survives:\n$destructured")
    }

    @Test
    fun `map size reads the entry count, not the array length`() {
        val lua = transpile("val r = ro.size")
        assertTrue("ktox_mapSize(ro)" in lua, "a map's size is its entry count:\n$lua")
        assertTrue("#(ro)" !in lua, "`#(m)` is 0 for a string-keyed table:\n$lua")
        // A LIST keeps the cheap length operator.
        val list = transpileList("val r = xs.size")
        assertTrue("#(xs)" in list, "a list keeps `#`:\n$list")
    }

    @Test
    fun `map plus and minus select the overload the operand's TYPE names`() {
        assertTrue("ktox_mapPlusPair(ro" in transpile("""val r = ro + ("z" to 9)"""))
        assertTrue("ktox_mapPlusMap(ro" in transpile("""val r = ro + ro"""))
        assertTrue("ktox_mapPlusPairs(ro" in transpile("""val r = ro + listOf("y" to 8, "z" to 9)"""))
        assertTrue("ktox_mapMinusKey(ro" in transpile("""val r = ro - "a""""))
        assertTrue("ktox_mapMinus(ro" in transpile("""val r = ro - listOf("a", "b")"""))
    }

    @Test
    fun `a MUTABLE map's compound assignment mutates in place`() {
        // The rebinding form (`m = ktox_mapPlus(m, pair)`) is correct only for a read-only
        // `var m: Map<K, V>`. On a MutableMap reached through a parameter the write VANISHED.
        val plusPair = transpile("""m += ("z" to 9)""")
        assertTrue("ktox_putPair(m," in plusPair, "`m += pair` puts in place:\n$plusPair")
        assertTrue("m = " !in plusPair, "and does not rebind the parameter:\n$plusPair")
        val plusMap = transpile("m += ro")
        assertTrue("ktox_putAll(m," in plusMap, "`m += other` putAlls in place:\n$plusMap")
        val minusKey = transpile("""m -= "a"""")
        assertTrue("ktox_removeKey(m," in minusKey, "`m -= key` removes in place:\n$minusKey")
        assertTrue("m = " !in minusKey, "and does not rebind:\n$minusKey")
        val minusKeys = transpile("""m -= listOf("a", "b")""")
        assertTrue("ktox_removeKeys(m," in minusKeys, "`m -= keys` removes each in place:\n$minusKeys")
    }

    @Test
    fun `a List of Pairs converts by key, a Map by copy`() {
        val fromPairs = transpileList("""val r = ps.toMap()""", extra = "ps: List<Pair<String, Int>>")
        assertTrue("ktox_pairsToMap(ps)" in fromPairs, "a list of pairs keys by its first component:\n$fromPairs")
        val fromMap = transpile("val r = ro.toMap()")
        assertTrue("ktox_toMap(ro)" in fromMap, "a map copies:\n$fromMap")
        val mutableCopy = transpile("val r = ro.toMutableMap()")
        assertTrue("ktox_toMap(ro)" in mutableCopy, "toMutableMap is the same shallow copy:\n$mutableCopy")
    }

    @Test
    fun `a mutation through a map VIEW fails the build rather than vanishing`() {
        // Kotlin's keys/values/entries are WRITE-THROUGH views: `m.keys.remove(k)` deletes the map
        // entry. ktox_keys builds a SNAPSHOT, so `ktox_remove(ktox_keys(m), "a")` mutated the copy
        // and dropped it — `m.keys.remove("a"); m["a"]` still answered 1 where Kotlin answers null.
        // A write that silently vanishes is the one outcome that must not ship; a build failure for a
        // rare idiom (always rewritable as `m.remove(k)`) is the honest answer.
        for (body in listOf(
            """m.keys.remove("a")""",
            "m.keys.clear()",
            "m.values.remove(1)",
            """m.entries.removeAll { it.value == 1 }""",
        )) {
            val thrown = runCatching { transpile(body) }.exceptionOrNull() as? KtoxUnsupportedException
            assertTrue(thrown != null, "`$body` must fail the build rather than mutate a snapshot")
            assertTrue(
                "view" in thrown.message.orEmpty(),
                "the rejection must say WHY: ${thrown?.message}",
            )
        }
        // READS through a view are what views are actually for — they must keep working.
        val read = transpile("""val r = m.keys.contains("a")""")
        assertTrue("ktox_keys(m)" in read, "a view READ still materializes:\n$read")
    }

    /** MAP_MEMBERS must actually be a superset of what MAP_FUNCTIONS claims — the reject-set's job. */
    @Test
    fun `the reject-set covers every claimed map function`() {
        val uncovered = KotlinMetadata.MAP_FUNCTIONS - KotlinMetadata.MAP_MEMBERS
        assertTrue(uncovered.isEmpty(), "MAP_FUNCTIONS names outside the reject-set: $uncovered")
    }

    private fun transpileList(
        body: String,
        extra: String = "xs: List<Int>",
    ): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file =
                File(tempDir, "TestList.kt").apply {
                    writeText("fun probe($extra) {\n    $body\n}\n")
                }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }
}
