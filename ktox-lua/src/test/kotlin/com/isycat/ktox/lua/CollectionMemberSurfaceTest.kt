package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * THE member-surface guarantee, lua side: a Kotlin collection member is either LOWERED to a
 * `ktox_` helper or REJECTED — never emitted as `receiver:member(...)`.
 *
 * A lua list is a plain table with no methods at all, so a colon call on one is a nil method the
 * first time it runs. That is the lua face of the JS defect in KTOX-ISSUES #220/#221, and it is
 * the same class as #219: a collection member with no lowering reaching runtime is the worst
 * outcome available, and it was the default for anything nobody happened to try.
 */
class CollectionMemberSurfaceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-collection-surface").toFile()

    private fun transpile(body: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file =
                File(tempDir, "Test.kt").apply {
                    writeText(
                        """
                        class Toast(val id: String, val n: Int)

                        class Panel {
                            fun run(q: MutableList<Toast>, m: MutableMap<String, Int>) {
                                $body
                            }
                        }
                        """.trimIndent(),
                    )
                }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private val calls: List<Pair<String, String>> =
        listOf(
            "add" to "q.add(Toast(\"a\", 1))",
            "addAll" to "q.addAll(listOf())",
            "remove" to "q.remove(Toast(\"a\", 1))",
            "removeAt" to "q.removeAt(0)",
            "removeAll" to "q.removeAll { t -> t.n == 1 }",
            "retainAll" to "q.retainAll { t -> t.n == 1 }",
            "removeFirst" to "q.removeFirst()",
            "removeLast" to "q.removeLast()",
            "clear" to "q.clear()",
            "sortBy" to "q.sortBy { t -> t.n }",
            "sortByDescending" to "q.sortByDescending { t -> t.n }",
            "reverse" to "q.reverse()",
            "shuffle" to "q.shuffle()",
            "fill" to "q.fill(Toast(\"a\", 1))",
            "removeIf" to "q.removeIf { t -> t.n == 1 }",
            "drop" to "val r = q.drop(1)",
            "take" to "val r = q.take(1)",
            "chunked" to "val r = q.chunked(2)",
            "distinct" to "val r = q.distinct()",
            "partition" to "val r = q.partition { t -> t.n == 1 }",
            "withIndex" to "val r = q.withIndex()",
            "groupBy" to "val r = q.groupBy { t -> t.id }",
            "sumOf" to "val r = q.sumOf { t -> t.n }",
            "fold" to "val r = q.fold(0) { a, t -> a + t.n }",
            "put" to "m.put(\"a\", 1)",
            "putAll" to "m.putAll(mapOf())",
            "getOrPut" to "val r = m.getOrPut(\"a\") { 1 }",
            // The in-place list mutators used to be BUILD REJECTIONS here while their copying twins
            // were all lowered. They route to ktox_ helpers now, which write back through the copying
            // sort — so #145's stability is inherited rather than re-derived.
            "sortWith" to "q.sortWith(compareBy { t -> t.n })",
            "sortDescending" to "q.sortDescending()",
            "replaceAll" to "q.replaceAll { t -> t }",
            "set" to "q.set(0, Toast(\"a\", 1))",
            "addFirst" to "q.addFirst(Toast(\"a\", 1))",
            "addLast" to "q.addLast(Toast(\"a\", 1))",
            "slice" to "val r = q.slice(0..1)",
            "takeLast" to "val r = q.takeLast(1)",
            "dropLast" to "val r = q.dropLast(1)",
            "get" to "val r = q.get(0)",
            "getOrElse" to "val r = q.getOrElse(0) { Toast(\"a\", 1) }",
            "toTypedArray" to "val r = q.toTypedArray()",
            "containsAll" to "val r = q.containsAll(listOf())",
            // A member with genuinely no lua lowering, so the REJECTION half of this test stays
            // proven: `withDefault` needs a defaulting wrapper type lua has no shape for, and a
            // verbatim `m:withDefault(fn)` is a nil method the first time it runs.
            "withDefault" to "val r = m.withDefault { 0 }",
        )

    @Test
    fun `no collection member is emitted as a colon call on a table`() {
        val verbatim = mutableListOf<String>()
        var rejected = 0
        var lowered = 0
        for ((member, body) in calls) {
            try {
                val lua = transpile(body)
                if (Regex("""\b[qm]:$member\(""").containsMatchIn(lua)) {
                    verbatim += "$member -> ${Regex("""[^\n]*\b[qm]:$member\([^\n]*""").find(lua)?.value?.trim()}"
                } else {
                    lowered++
                }
            } catch (e: KtoxUnsupportedException) {
                assertTrue(member in e.message.orEmpty(), "the rejection of '$member' must name it: ${e.message}")
                rejected++
            }
        }
        assertTrue(
            verbatim.isEmpty(),
            "a lua table has no methods — these are a nil call at first use:\n" +
                verbatim.joinToString("\n") { "  $it" },
        )
        assertTrue(lowered > 0 && rejected > 0, "expected both lowered and rejected members")
    }

    /**
     * #219: every helper that is not one of the (k, v) map forms hands its callback ONE element, so
     * a destructured parameter has to unpack that element. Emitting two positional parameters left
     * the second one nil, and it died a frame deep inside the helper.
     */
    @Test
    fun `a destructured lambda parameter unpacks one element for every single-element helper`() {
        val overEntries =
            listOf("find", "firstOrNull", "filter", "any", "all", "none", "count", "sumOf", "forEach", "map")
        for (member in overEntries) {
            val body =
                when (member) {
                    "sumOf" -> "val r = m.entries.$member { (_, v) -> v }"
                    "count", "any", "all", "none" -> "val r = m.entries.$member { (_, v) -> v > 0 }"
                    "find", "firstOrNull", "filter" -> "val r = m.entries.$member { (_, v) -> v > 0 }"
                    else -> "val r = m.entries.$member { (_, v) -> v }"
                }
            val lua = transpile(body)
            // Either the call routes to a (k, v) map helper — which really does take two params —
            // or the lambda takes ONE element and unpacks it. What must never appear is a
            // two-parameter lambda handed to a one-argument callback.
            val twoParam = Regex("""function\(_, v\)""").containsMatchIn(lua)
            val mapHelper = Regex("""ktox_map[A-Z]""").containsMatchIn(lua)
            assertTrue(
                !twoParam || mapHelper,
                "$member: a destructured parameter became two positional params against a " +
                    "one-argument callback — the second is always nil:\n$lua",
            )
        }
    }

    @Test
    fun `the destructured find that broke pocket2 unpacks its element`() {
        val lua = transpile("val r = m.entries.find { (_, v) -> v > 0 }")
        assertTrue("function(__ktox_e)" in lua, "find's lambda takes the element itself:\n$lua")
        assertTrue("__ktox_e.value" in lua, "and reads the entry record's value by name:\n$lua")
        // `map.entries` has ALREADY rendered as ktox_entries(m). Materializing it again gives
        // records of INDEX to record, so `.value` is the inner record and every read off it is
        // wrong — the same defect one layer down, and it survives the two assertions above.
        assertTrue(
            "ktox_entries(ktox_entries(" !in lua,
            "the entries receiver must not be materialized twice:\n$lua",
        )
    }

    /** The same guarantee for a NON-destructured op — the double wrap hit those too. */
    @Test
    fun `an entries op materializes its record array exactly once`() {
        val lua = transpile("val r = m.entries.find { it.value > 0 }")
        assertTrue(
            "ktox_entries(ktox_entries(" !in lua,
            "the entries receiver must not be materialized twice:\n$lua",
        )
    }

    /** A map (k, v) helper still gets its two parameters — the fix must not invert. */
    @Test
    fun `a map k-v helper keeps its key and value parameters`() {
        val lua = transpile("val r = m.entries.filter { (_, v) -> v > 0 }")
        assertTrue("ktox_mapFilter" in lua, "a destructured entries filter routes to the map helper:\n$lua")
        assertTrue(Regex("""function\(_, v\)""").containsMatchIn(lua), "and keeps (k, v):\n$lua")
    }

    /**
     * `mapValues`/`mapKeys` are NOT in the (k, v) family — this test used to assert they were.
     *
     * Kotlin hands those lambdas a `Map.Entry`, so the ENTRY spelling `{ it.value * 2 }` — the
     * canonical idiom — is what the emitter renders a ONE-parameter function for. Against the old
     * `fn(k, v)` helper contract `it` bound to the KEY and `it.value` was nil: either nil
     * arithmetic, or a map of all-nil values, which in Lua IS an empty map. Both spellings now
     * resolve against the one entry record the helper passes.
     */
    @Test
    fun `mapValues hands its lambda a single entry, both spellings`() {
        val entryLambda = transpile("val r = m.mapValues { it.value * 2 }")
        assertTrue(
            Regex("""ktox_mapValues\(m, function\(it\)""").containsMatchIn(entryLambda),
            "the entry lambda stays one-parameter:\n$entryLambda",
        )
        val destructured = transpile("val r = m.mapValues { (_, v) -> v * 2 }")
        assertTrue("ktox_mapValues" in destructured, "mapValues routes to the map helper:\n$destructured")
        assertTrue(
            "function(__ktox_e)" in destructured,
            "a destructured parameter unpacks the ONE entry record:\n$destructured",
        )
        assertTrue(
            "__ktox_e.value" in destructured || "__ktox_e[2]" in destructured,
            "and reads the value off it:\n$destructured",
        )
    }
}
