package com.isycat.ktox.js

import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * THE member-surface guarantee for the MAP and SET surfaces: a member is either LOWERED or
 * REJECTED — never emitted verbatim onto a JS Map/Set/Array that has no such method, and never
 * lowered to an ARRAY shape when the runtime value is a Map or a Set.
 *
 * [CollectionMemberSurfaceTest] fires only for `ITERABLE_FUNCTIONS || MUTABLE_COLLECTION_MEMBERS`,
 * so every map member outside those sets sailed through to verbatim emission — `m.getOrElse(…)`,
 * `m.toMap()`, `m.mapValues { … }`, `m.filterKeys { … }`, `e.component1()`. Seven of those names are
 * in `MAP_FUNCTIONS`, i.e. core CLAIMED them and this emitter never implemented them: pocket2
 * KTOX-ISSUES #234's asymmetry exactly, one type over.
 *
 * The Set half is the same defect wearing the other shape. `listReceiver` (the `Array.from(set)`
 * snapshot) was applied per-branch, so `s.take(2)` emitted `s.slice(0, 2)` and `s.addAll(xs)` emitted
 * `s.push(...xs)` — real methods, wrong prototype, `TypeError` at first use. In panorama an uncaught
 * throw abandons the rest of the script, so one such call takes the panel AND its caller (#220/#221).
 */
class JsMapSetMemberSurfaceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-mapset-surface").toFile()

    /** Exactly what a JS `Map` carries — the only names a map receiver may be handed. */
    private val mapPrototype =
        setOf("clear", "delete", "entries", "forEach", "get", "has", "keys", "set", "values", "size")

    /** Exactly what a JS `Set` carries. */
    private val setPrototype =
        setOf("add", "clear", "delete", "entries", "forEach", "has", "keys", "values", "size")

    private fun transpile(body: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file =
                File(tempDir, "Test.kt").apply {
                    writeText(
                        """
                        fun probe(
                            m: MutableMap<String, Int>,
                            ro: Map<String, Int>,
                            s: MutableSet<String>,
                            rs: Set<Int>,
                        ) {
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

    private val mapCalls: List<Pair<String, String>> =
        listOf(
            "get" to "val r = ro.get(\"a\")",
            "getValue" to "val r = ro.getValue(\"a\")",
            "getOrElse" to "val r = ro.getOrElse(\"a\") { 0 }",
            "getOrDefault" to "val r = ro.getOrDefault(\"a\", 0)",
            "getOrPut" to "val r = m.getOrPut(\"a\") { 0 }",
            "putIfAbsent" to "val r = m.putIfAbsent(\"a\", 0)",
            "containsKey" to "val r = ro.containsKey(\"a\")",
            "containsValue" to "val r = ro.containsValue(1)",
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
            "map" to "val r = ro.map { it.key }",
            "mapNotNull" to "val r = ro.mapNotNull { it.key }",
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

    private val setCalls: List<Pair<String, String>> =
        listOf(
            "add" to "val r = s.add(\"x\")",
            "addAll" to "val r = s.addAll(listOf(\"x\"))",
            "remove" to "val r = s.remove(\"x\")",
            "removeAll" to "val r = s.removeAll(listOf(\"x\"))",
            "retainAll" to "val r = s.retainAll(listOf(\"x\"))",
            "containsAll" to "val r = s.containsAll(listOf(\"x\"))",
            "contains" to "val r = rs.contains(1)",
            "take" to "val r = rs.take(2)",
            "drop" to "val r = rs.drop(1)",
            "indexOf" to "val r = rs.indexOf(1)",
            "flatMap" to "val r = rs.flatMap { listOf(it) }",
            "union" to "val r = rs union rs",
            "intersect" to "val r = rs intersect rs",
            "subtract" to "val r = rs subtract rs",
            "sorted" to "val r = rs.sorted()",
            "map" to "val r = rs.map { it }",
            "filter" to "val r = rs.filter { it > 0 }",
            "toList" to "val r = rs.toList()",
        )

    @Test
    fun `no map member is emitted verbatim onto a JS Map`() {
        assertSurfaceHolds(mapCalls, "m|ro", mapPrototype, "a JS Map")
    }

    @Test
    fun `no set member is emitted verbatim onto a JS Set`() {
        assertSurfaceHolds(setCalls, "s|rs", setPrototype, "a JS Set")
    }

    private fun assertSurfaceHolds(
        calls: List<Pair<String, String>>,
        receivers: String,
        available: Set<String>,
        shape: String,
    ) {
        val verbatim = mutableListOf<String>()
        val lowered = mutableListOf<String>()
        val rejected = mutableListOf<String>()
        for ((member, body) in calls) {
            try {
                val js = transpile(body)
                val emittedRaw = Regex("""\b($receivers)\.$member\(""").containsMatchIn(js)
                if (emittedRaw && member !in available) {
                    verbatim +=
                        "$member -> ${Regex("""[^\n]*\b($receivers)\.$member\([^\n]*""").find(js)?.value?.trim()}"
                } else {
                    lowered += member
                }
            } catch (e: KtoxUnsupportedException) {
                assertTrue(
                    member in e.message.orEmpty(),
                    "the rejection of '$member' must name it: ${e.message}",
                )
                rejected += member
            }
        }
        assertTrue(
            verbatim.isEmpty(),
            "these reached $shape verbatim and are a TypeError at first use — lower them or reject " +
                "them by name:\n" + verbatim.joinToString("\n") { "  $it" },
        )
        assertTrue(lowered.isNotEmpty(), "expected some lowered members")
    }

    @Test
    fun `a map VIEW is the shape its Kotlin type says, so its size and membership follow it`() {
        // `m.keys` and `m.entries` RENDERED an Array while their Kotlin TYPE is a Set, so the `.size`/`has`
        // branches picked the Set forms: `Array.from(m.keys()).size` was `undefined`, and
        // `m.keys.isNotEmpty()` became `undefined > 0` — FALSE for a non-empty map, with the
        // opposite answer from `isEmpty()`. Neither threw. The two are the Sets Kotlin types them as now
        // (`new Set(…)`, which has a `size`); `values` types as a Collection and is the Array one is here,
        // read with `.length`.
        for (view in listOf("keys", "entries")) {
            val size = transpile("val r = ro.$view.size")
            assertTrue("new Set(" in size && ".size" in size, "`ro.$view.size` is a Set's size:\n$size")
            assertTrue("Array.from(ro.$view())" !in size, "`ro.$view` is no Array snapshot any more:\n$size")
        }
        val values = transpile("val r = ro.values.size")
        assertTrue("Array.from(ro.values()).length" in values, "`ro.values.size` is an Array's length:\n$values")
        val notEmpty = transpile("val r = ro.keys.isNotEmpty()")
        assertTrue("undefined" !in notEmpty, "no undefined comparison:\n$notEmpty")
        assertTrue(
            ".length > 0" in notEmpty || ".size > 0" in notEmpty,
            "`ro.keys.isNotEmpty()` must answer a real emptiness test:\n$notEmpty",
        )
        val contains = transpile("""val r = ro.keys.contains("b")""")
        assertTrue(
            Regex("""Array\.from\([^)]*\)\.has\(""").containsMatchIn(contains).not(),
            "`.has` on an Array snapshot is a TypeError:\n$contains",
        )
        assertTrue("""new Set(ro.keys()).has("b")""" in contains, "membership asks the Set:\n$contains")
    }

    @Test
    fun `key in map is containsKey, not an Array includes`() {
        // `m.containsKey(k)` was already `m.has(k)` — the two spellings of ONE Kotlin call
        // disagreed, and `in` lost: `m.includes is not a function`.
        val inOp = transpile("""val r = "b" in ro""")
        assertTrue("ro.has(\"b\")" in inOp, "`in` on a map is `.has`:\n$inOp")
        val notIn = transpile("""val r = "b" !in ro""")
        assertTrue("!ro.has(\"b\")" in notIn, "`!in` negates it:\n$notIn")
    }

    @Test
    fun `an op on a map receiver iterates ENTRY RECORDS`() {
        // A JS Map has NO filter/map/some/every/reduce, so these were TypeErrors; `forEach` DOES
        // exist and is worse — its callback is `(value, key, map)`, so `e` bound to the VALUE and
        // `e.value` was undefined. NaN, no error.
        for (body in listOf(
            "val r = ro.filter { it.value > 0 }",
            "val r = ro.map { it.key }",
            "val r = ro.mapNotNull { it.key }",
            "val r = ro.any { it.value > 0 }",
            "val r = ro.all { it.value > 0 }",
            "val r = ro.count { it.value > 0 }",
            "val r = ro.maxByOrNull { it.value }",
            "ro.forEach { e -> println(e.value) }",
        )) {
            val js = transpile(body)
            assertTrue(
                "e.key = e[0]" in js,
                "`$body` must iterate the entry records `entries` builds:\n$js",
            )
        }
        // Kotlin's Map.filter answers a MAP, so the filtered entries are rewrapped.
        val filtered = transpile("val r = ro.filter { it.value > 0 }")
        assertTrue("new Map(" in filtered, "filter on a map answers a Map:\n$filtered")
    }

    @Test
    fun `a Set factory builds a Set, whichever factory it is`() {
        // The branch was gated on two hardcoded names, so `hashSetOf`/`linkedSetOf`/`emptySet`
        // emitted ARRAYS — while core's `resolvesToSetType()` believed they were Sets, so member
        // dispatch picked `.size`/`.has`/`.add` on an Array. Dedupe silently gone, reads undefined.
        for (factory in listOf("setOf", "mutableSetOf", "hashSetOf", "linkedSetOf", "linkedHashSetOf")) {
            val js = transpile("val r = $factory(1, 1, 2)")
            assertTrue("new Set(" in js, "$factory must build a Set:\n$js")
        }
        val empty = transpile("val r: Set<Int> = emptySet()")
        assertTrue("new Set()" in empty, "emptySet() must be an empty Set, not []:\n$empty")
        // A sorted set is the runtime's Set that keeps its order on every add, not a Set sorted once.
        val sorted = transpile("val r = sortedSetOf(2, 1)")
        assertTrue("new ktox_SortedSet(undefined, [2, 1])" in sorted, "sortedSetOf must build the sorted set:\n$sorted")
    }

    @Test
    fun `Set add and addAll are VALUES carrying Kotlin's Boolean`() {
        // These were `writer.line(...)` statement-only and returned "", so `return s.add(k)` emitted
        // `return ;` — and in condition position `if (s.add(k))` emitted `if ()`, a SyntaxError,
        // having already added TWICE. The `if (seen.add(k))` dedupe idiom silently never fired.
        val expr = transpile("val r: Boolean = s.add(\"k\")")
        assertTrue("return ;" !in expr && "= ;" !in expr, "add must produce a value:\n$expr")
        assertTrue("__s.size" in expr, "and answer whether the element was new:\n$expr")
        val cond = transpile("if (s.add(\"k\")) println(\"new\")")
        assertTrue("if ()" !in cond, "a condition-position add must not empty the condition:\n$cond")
        assertTrue(
            Regex("""s\.add\("k"\);\s*\n\s*s\.add\("k"\);""").containsMatchIn(cond).not(),
            "and must not add twice:\n$cond",
        )
        val all = transpile("val r: Boolean = s.addAll(listOf(\"x\"))")
        assertTrue(".push(" !in all, "addAll on a Set must not push:\n$all")
    }

    @Test
    fun `removeAll and retainAll split by receiver shape AND by overload`() {
        // On a Set the Array compact-in-place loop read `__a.length` (undefined), so the loop never
        // ran, `__a.length = __w` created a junk property, and it returned TRUE — a silent no-op
        // CLAIMING it changed the collection. And the collection overload was invoked as `__p(elem)`,
        // so `xs.removeAll(listOf(1))` was `__p is not a function`.
        val setColl = transpile("val r = s.removeAll(listOf(\"x\"))")
        assertTrue("__a.length = __w" !in setColl, "a Set is not compacted like an Array:\n$setColl")
        assertTrue(".delete(" in setColl, "it deletes through the Set:\n$setColl")
        val setPred = transpile("val r = s.removeAll { it == \"x\" }")
        assertTrue(".delete(" in setPred, "the predicate overload deletes too:\n$setPred")
        val listColl = transpileList("val r = xs.removeAll(listOf(1))")
        assertTrue("__p(" !in listColl, "a COLLECTION operand is not callable:\n$listColl")
    }

    @Test
    fun `a MUTABLE map's compound assignment mutates in place`() {
        // Both emitters REBOUND the variable, so the write vanished for any map not reached through
        // a local — and for a `val` local JS made it a hard `TypeError: Assignment to constant
        // variable`, which in panorama abandons the rest of the script.
        val plusPair = transpile("""m += ("z" to 9)""")
        assertTrue(".set(" in plusPair, "`m += pair` sets in place:\n$plusPair")
        assertTrue("new Map([..." !in plusPair, "and does not rebuild the map:\n$plusPair")
        val minusKey = transpile("""m -= "a"""")
        assertTrue(".delete(" in minusKey, "`m -= key` deletes in place:\n$minusKey")
        val localVal = transpileLocal()
        assertTrue(
            Regex("""const m = new Map\(\);\s*\n\s*m = """).containsMatchIn(localVal).not(),
            "a `val` local must never be assigned:\n$localVal",
        )
    }

    @Test
    fun `Set algebra answers a Set`() {
        for ((body, marker) in listOf(
            "val r = rs union rs" to "new Set(",
            "val r = rs intersect rs" to "new Set(",
            "val r = rs subtract rs" to "new Set(",
            "val r = rs + rs" to "new Set(",
            "val r = rs - rs" to "new Set(",
        )) {
            val js = transpile(body)
            assertTrue(marker in js, "`$body` must answer a Set:\n$js")
            assertTrue(" union " !in js && " intersect " !in js && " subtract " !in js, "no raw infix:\n$js")
        }
    }

    @Test
    fun `a mutation through a map VIEW fails the build rather than vanishing`() {
        // Kotlin's keys/values/entries are WRITE-THROUGH views: `m.keys.remove(k)` deletes the map
        // entry. Every view lowering here is a SNAPSHOT (`new Set(…)`, `Array.from(…)`), so the mutation
        // landed on the copy and was discarded with no error at all. A build failure for a rare idiom
        // (always rewritable as `m.remove(k)`) beats a write that silently vanishes.
        for (body in listOf(
            """m.keys.remove("a")""",
            "m.keys.clear()",
            "m.values.remove(1)",
            """m.entries.removeAll { it.value == 1 }""",
        )) {
            val thrown = runCatching { transpile(body) }.exceptionOrNull() as? KtoxUnsupportedException
            assertTrue(thrown != null, "`$body` must fail the build rather than mutate a snapshot")
            assertTrue("view" in thrown.message.orEmpty(), "the rejection must say WHY: ${thrown?.message}")
        }
        // READS through a view are what views are actually for — they must keep working.
        val read = transpile("""val r = ro.keys.contains("a")""")
        assertTrue("new Set(ro.keys())" in read, "a view READ still materializes:\n$read")
    }

    /** The reject-set has to be a superset of what core CLAIMS, or the guard has holes by design. */
    @Test
    fun `the reject-set covers every claimed map function`() {
        val uncovered = KotlinMetadata.MAP_FUNCTIONS - KotlinMetadata.MAP_MEMBERS
        assertTrue(uncovered.isEmpty(), "MAP_FUNCTIONS names outside the reject-set: $uncovered")
    }

    private fun transpileList(body: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file =
                File(tempDir, "TestList.kt").apply {
                    writeText("fun probe(xs: MutableList<Int>) {\n    $body\n}\n")
                }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun transpileLocal(): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file =
                File(tempDir, "TestLocal.kt").apply {
                    writeText(
                        """
                        fun probe(): Int {
                            val m = mutableMapOf<String, Int>()
                            m += ("z" to 9)
                            return m.size
                        }
                        """.trimIndent(),
                    )
                }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }
}
