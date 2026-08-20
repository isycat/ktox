package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The RUNTIME contract of the MAP, SET and SCOPE-FUNCTION lowerings, EXECUTED under node in a STRICT
 * module — every expected value produced by calling the REAL Kotlin stdlib in the test JVM, so these
 * are Kotlin parity by construction rather than by the author's recollection of the contract.
 *
 * Emission alone is not the guarantee here, because the worst defects on this surface did not throw.
 * `m.keys.isNotEmpty()` was `undefined > 0` — FALSE for a non-empty map, with `isEmpty()` answering
 * false as well, so both answers were wrong in opposite directions. `m.forEach { e -> … }` ran (a JS
 * Map HAS forEach) with `e` bound to the VALUE, so `e.value` was undefined and the total came out
 * NaN. `getOrDefault` used `??`, which treats a STORED null as absent. `s.add(k)` returned undefined,
 * so `if (seen.add(k))` never fired. Strict mode is load-bearing too: the old `run` lowering relied
 * on an arrow function carrying a rebound `this`, which is a TypeError under strict.
 */
class JsMapSetRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-mapset-runtime").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun jsString(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun jsLiteral(v: Any?): String =
        when (v) {
            null -> "null"
            is String -> jsString(v)
            is Boolean, is Int, is Long, is Double -> v.toString()
            is List<*> -> v.joinToString(", ", "[", "]") { jsLiteral(it) }
            else -> error("no JS literal for ${v::class}")
        }

    /**
     * Transpiles one zero-argument Kotlin function per case and asserts, under node, that the emitted
     * JS answers what Kotlin answered. [prelude] carries shared Kotlin declarations.
     */
    private fun assertKotlinParity(
        cases: List<Pair<String, Any?>>,
        prelude: String = "",
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val kotlin =
            prelude + "\n" + cases.mapIndexed { i, (expr, _) -> "fun case$i() = $expr" }.joinToString("\n\n")
        val js = transpile(kotlin)
        // `?? null` normalizes JS `undefined` to `null` before comparing. That is not papering over
        // a lowering defect: `Map.prototype.get` answers `undefined` on a miss where Kotlin's `V?`
        // answers null, and that divergence is inherent to representing a Kotlin Map as a JS Map. It
        // is invisible to every Kotlin-shaped consumer (`?:`, `?.`, `!= null` all treat undefined as
        // null) and only shows under strict identity comparison, which is what this harness does.
        val checks =
            cases.mapIndexed { i, (expr, expected) ->
                "assert.deepStrictEqual(case$i() ?? null, ${jsLiteral(expected)}, ${jsString(expr)});"
            }.joinToString("\n")
        val script =
            """
            "use strict";
            const assert = require("node:assert/strict");

            $js

            $checks
            """.trimIndent()
        val scriptFile = File(tempDir, "runtime-check.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "the emitted JS did not satisfy the Kotlin contract:\n$output\n\n$script")
    }

    private val m = mapOf("a" to 1, "b" to 2, "c" to 0)
    private val mSrc = """mapOf("a" to 1, "b" to 2, "c" to 0)"""

    @Test
    fun `plus and minus chains keep the receiver's collection kind`() {
        // `m1 + m2 + m3` nests, so the outer operator's left operand is the inner chain — an
        // expression the factory/type sniffs could not name. Lists got the chain case in #202;
        // maps and sets did not, and a raw JS `+` on two of these STRINGIFIES both operands
        // (KTOX-ISSUES #276's routing half).
        assertKotlinParity(
            listOf(
                """(mapOf("a" to 1) + mapOf("b" to 2) + mapOf("c" to 3)).size""" to
                    (mapOf("a" to 1) + mapOf("b" to 2) + mapOf("c" to 3)).size,
                """(mapOf("a" to 1) + mapOf("b" to 2) + ("d" to 4))["d"]""" to
                    (mapOf("a" to 1) + mapOf("b" to 2) + ("d" to 4))["d"],
                """(mapOf("a" to 1, "z" to 26) + mapOf("d" to 4) - "a").size""" to
                    (mapOf("a" to 1, "z" to 26) + mapOf("d" to 4) - "a").size,
                """(setOf(1, 2) + setOf(2, 3) + 3).joinToString(",")""" to
                    (setOf(1, 2) + setOf(2, 3) + 3).joinToString(","),
                """(listOf(1, 2, 1) - 1 + 9).joinToString(",")""" to
                    (listOf(1, 2, 1) - 1 + 9).joinToString(","),
            ),
        )
    }

    @Test
    fun `a spread of pairs becomes the map's entries`() {
        // `mapOf(*pairs)` spliced the ARRAY in as ONE [k, v] entry, keyed by the array itself.
        assertKotlinParity(
            listOf(
                """mapOf(*arrayOf("a" to 1, "b" to 2)).size""" to
                    mapOf(*arrayOf("a" to 1, "b" to 2)).size,
                """mapOf(*arrayOf("a" to 1, "b" to 2))["b"]""" to
                    mapOf(*arrayOf("a" to 1, "b" to 2))["b"],
                """mapOf("z" to 0, *arrayOf("a" to 1, "b" to 2), "c" to 3).keys.toList()""" to
                    mapOf("z" to 0, *arrayOf("a" to 1, "b" to 2), "c" to 3).keys.toList(),
            ),
        )
    }

    @Test
    fun `map views answer real sizes and memberships`() {
        assertKotlinParity(
            listOf(
                // Every one of these read `.size` off an Array — undefined — and never threw.
                "$mSrc.keys.size" to m.keys.size,
                "$mSrc.values.size" to m.values.size,
                "$mSrc.entries.size" to m.entries.size,
                // `undefined > 0` is FALSE for a non-empty map, and `undefined === 0` false too:
                // both spellings wrong, in opposite directions.
                "$mSrc.keys.isNotEmpty()" to m.keys.isNotEmpty(),
                "$mSrc.keys.isEmpty()" to m.keys.isEmpty(),
                "emptyMap<String, Int>().keys.isEmpty()" to emptyMap<String, Int>().keys.isEmpty(),
                // `Array.from(m.keys()).has(k)` is a TypeError.
                """$mSrc.keys.contains("b")""" to m.keys.contains("b"),
                """$mSrc.keys.contains("zz")""" to m.keys.contains("zz"),
                "$mSrc.values.contains(2)" to m.values.contains(2),
                "$mSrc.keys.first()" to m.keys.first(),
                "$mSrc.keys.toList()" to m.keys.toList(),
            ),
        )
    }

    @Test
    fun `key in map is the containsKey question`() {
        assertKotlinParity(
            listOf(
                // `m.includes is not a function` — while `m.containsKey("b")` was already correct.
                """"b" in $mSrc""" to ("b" in m),
                """"zz" in $mSrc""" to ("zz" in m),
                """"b" !in $mSrc""" to ("b" !in m),
                """$mSrc.containsKey("b")""" to m.containsKey("b"),
            ),
        )
    }

    @Test
    fun `every iterable op on a map iterates its entries`() {
        assertKotlinParity(
            listOf(
                // `m.filter is not a function`; and Kotlin's Map.filter answers a MAP.
                "$mSrc.filter { it.value > 0 }.size" to m.filter { it.value > 0 }.size,
                """$mSrc.filter { it.value > 0 }["a"]""" to m.filter { it.value > 0 }["a"],
                """$mSrc.filter { it.value > 0 }["c"]""" to m.filter { it.value > 0 }["c"],
                "$mSrc.filterNot { it.value > 0 }.size" to m.filterNot { it.value > 0 }.size,
                // These answer LISTS in Kotlin, and did not throw quietly — they threw loudly.
                "$mSrc.map { it.key }" to m.map { it.key },
                "$mSrc.mapNotNull { if (it.value > 0) it.key else null }" to
                    m.mapNotNull { if (it.value > 0) it.key else null },
                "$mSrc.any { it.value > 1 }" to m.any { it.value > 1 },
                "$mSrc.all { it.value >= 0 }" to m.all { it.value >= 0 },
                "$mSrc.none { it.value > 9 }" to m.none { it.value > 9 },
                "$mSrc.count { it.value > 0 }" to m.count { it.value > 0 },
                "$mSrc.maxByOrNull { it.value }?.key" to m.maxByOrNull { it.value }?.key,
                "$mSrc.minByOrNull { it.value }?.key" to m.minByOrNull { it.value }?.key,
                "$mSrc.entries.sumOf { it.value }" to m.entries.sumOf { it.value },
                "$mSrc.values.sum()" to m.values.sum(),
                // Insertion ORDER matches Kotlin — a JS Map is insertion-ordered.
                """$mSrc.keys.joinToString(",")""" to m.keys.joinToString(","),
                // The empty receiver.
                "emptyMap<String, Int>().map { it.key }" to emptyMap<String, Int>().map { it.key },
                "emptyMap<String, Int>().maxByOrNull { it.value }?.key" to
                    emptyMap<String, Int>().maxByOrNull { it.value }?.key,
            ),
        )
    }

    @Test
    fun `a map forEach visits entry records, not values`() {
        // `m.forEach { e -> n += e.value }` did NOT throw — a JS Map has forEach, but its callback is
        // `(value, key, map)`, so `e` bound to the value and `e.value` was undefined: NaN vs 3.
        var expected = 0
        m.forEach { e -> expected += e.value }
        var destructured = ""
        m.forEach { (k, v) -> destructured += "$k$v" }
        assertKotlinParity(
            listOf(
                "sumViaForEach()" to expected,
                "keysViaDestructuring()" to destructured,
            ),
            prelude =
                """
                fun sumViaForEach(): Int {
                    var n = 0
                    $mSrc.forEach { e -> n += e.value }
                    return n
                }

                fun keysViaDestructuring(): String {
                    var s = ""
                    $mSrc.forEach { (k, v) -> s += "${'$'}k${'$'}v" }
                    return s
                }
                """.trimIndent(),
        )
    }

    @Test
    fun `the map members core claimed are lowered and correct`() {
        val withNull = mapOf("a" to null)
        assertKotlinParity(
            listOf(
                // Every one of these was `is not a function`.
                """$mSrc.getOrElse("zz") { 7 }""" to m.getOrElse("zz") { 7 },
                """$mSrc.getOrElse("a") { 7 }""" to m.getOrElse("a") { 7 },
                "$mSrc.toMap().size" to m.toMap().size,
                "$mSrc.toMutableMap().size" to m.toMutableMap().size,
                """$mSrc.mapValues { it.value * 2 }["a"]""" to m.mapValues { it.value * 2 }["a"],
                """$mSrc.mapKeys { it.key + "!" }["a!"]""" to m.mapKeys { it.key + "!" }["a!"],
                """$mSrc.filterKeys { k -> k != "a" }.size""" to m.filterKeys { it != "a" }.size,
                """$mSrc.filterKeys { k -> k != "a" }["a"]""" to m.filterKeys { it != "a" }["a"],
                "$mSrc.filterValues { v -> v > 0 }.size" to m.filterValues { it > 0 }.size,
                "$mSrc.entries.first().component1()" to m.entries.first().component1(),
                "$mSrc.entries.first().component2()" to m.entries.first().component2(),
                // `??` treated a STORED null as absent — this answered 7 where Kotlin answers null.
                """mapOf("a" to null).getOrDefault("a", 7)""" to withNull.getOrDefault("a", 7),
                """$mSrc.getOrDefault("zz", 7)""" to m.getOrDefault("zz", 7),
                // Read BY NAME: a positional read swaps these.
                """$mSrc.getOrDefault(defaultValue = 7, key = "zz")""" to m.getOrDefault("zz", 7),
                // `List<Pair>.toMap()` was `ps.toMap is not a function`.
                """listOf("a" to 1, "b" to 2).toMap()["b"]""" to listOf("a" to 1, "b" to 2).toMap()["b"],
                """listOf("a" to 1, "a" to 2).toMap()["a"]""" to listOf("a" to 1, "a" to 2).toMap()["a"],
            ),
        )
    }

    @Test
    fun `the map builders answer maps`() {
        // All four were hard TRANSPILER errors, which made `xs.groupBy { … }` — the ordinary way to
        // build a Map — unusable from JS/panorama entirely.
        val xs = listOf(1, 2, 3, 4)
        assertKotlinParity(
            listOf(
                "listOf(1, 2, 3, 4).groupBy { it % 2 }.size" to xs.groupBy { it % 2 }.size,
                "listOf(1, 2, 3, 4).groupBy { it % 2 }[0]" to xs.groupBy { it % 2 }[0],
                "listOf(1, 2, 3, 4).associateWith { it * 2 }[3]" to xs.associateWith { it * 2 }[3],
                "listOf(1, 2, 3, 4).associateBy { it * 2 }[6]" to xs.associateBy { it * 2 }[6],
                "listOf(1, 2, 3, 4).associate { it to it * 3 }[2]" to xs.associate { it to it * 3 }[2],
                // The single most common real shape.
                "listOf(1, 2, 3, 4).groupBy { it % 2 }.mapValues { it.value.size }[1]" to
                    xs.groupBy { it % 2 }.mapValues { it.value.size }[1],
                "listOf(1, 2, 3, 4).sumOf { it * 2 }" to xs.sumOf { it * 2 },
                "listOf(1, 2, 3, 4).sum()" to xs.sum(),
                "emptyList<Int>().groupBy { it }.size" to emptyList<Int>().groupBy { it }.size,
            ),
        )
    }

    @Test
    fun `a mutable map's writes reach the map the caller holds`() {
        // Both the rebinding compound-assign and put/remove's return value live here. `probe(t)`
        // then reading `t` is the whole point: a rebind is invisible to the caller.
        val t = mutableMapOf("a" to 1)
        val kotlinPut = t.put("a", 5)
        val kotlinRemove = t.remove("a")
        assertKotlinParity(
            listOf(
                "putReturnsPrevious()" to kotlinPut,
                "removeReturnsPrevious()" to kotlinRemove,
                "plusAssignReachesTheCaller()" to 9,
                "minusAssignReachesTheCaller()" to null,
                "plusAssignOnAValLocal()" to 1,
            ),
            prelude =
                """
                fun putReturnsPrevious(): Int? {
                    val t = mutableMapOf("a" to 1)
                    return t.put("a", 5)
                }

                fun removeReturnsPrevious(): Int? {
                    val t = mutableMapOf("a" to 5)
                    return t.remove("a")
                }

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

                fun plusAssignOnAValLocal(): Int {
                    val m = mutableMapOf<String, Int>()
                    m += ("z" to 9)
                    return m.size
                }
                """.trimIndent(),
        )
    }

    @Test
    fun `every Set factory dedupes and every Set member answers`() {
        assertKotlinParity(
            listOf(
                "setOf(1, 1, 2).size" to setOf(1, 1, 2).size,
                "hashSetOf(1, 1, 2).size" to hashSetOf(1, 1, 2).size,
                "linkedSetOf(1, 1, 2).size" to linkedSetOf(1, 1, 2).size,
                "emptySetSize()" to emptySet<Int>().size,
                "emptySetContains()" to emptySet<Int>().contains(1),
                "sortedSetOf(3, 1, 2).toList()" to sortedSetOf(3, 1, 2).toList(),
                // `s.slice`/`s.indexOf`/`s.push` are all `is not a function` on a Set.
                "setOf(1, 2, 3).take(2)" to setOf(1, 2, 3).take(2),
                "setOf(1, 2, 3).drop(1)" to setOf(1, 2, 3).drop(1),
                "setOf(1, 2, 3).indexOf(2)" to setOf(1, 2, 3).indexOf(2),
                "setOf(1, 2, 3).containsAll(listOf(1, 3))" to setOf(1, 2, 3).containsAll(listOf(1, 3)),
                "setOf(1, 2, 3).containsAll(listOf(1, 9))" to setOf(1, 2, 3).containsAll(listOf(1, 9)),
                "setOf(1, 2, 3).sorted()" to setOf(1, 2, 3).sorted(),
            ),
            prelude =
                """
                fun emptySetSize(): Int { val s: Set<Int> = emptySet(); return s.size }
                fun emptySetContains(): Boolean { val s: Set<Int> = emptySet(); return s.contains(1) }
                """.trimIndent(),
        )
    }

    @Test
    fun `Set algebra answers a deduped Set`() {
        val a = setOf(1, 2)
        val b = setOf(2, 3)
        assertKotlinParity(
            listOf(
                // `a union b` was a SyntaxError; `a + b` was the string "[object Set][object Set]"
                // and `a - b` was NaN — neither threw.
                "(setOf(1, 2) union setOf(2, 3)).size" to (a union b).size,
                "(setOf(1, 2) union setOf(2, 3)).toList()" to (a union b).toList(),
                "(setOf(1, 2) intersect setOf(2, 3)).toList()" to (a intersect b).toList(),
                "(setOf(1, 2) subtract setOf(2, 3)).toList()" to (a subtract b).toList(),
                "(setOf(1, 2) + setOf(2, 3)).size" to (a + b).size,
                "(setOf(1, 2) - setOf(2, 3)).toList()" to (a - b).toList(),
                "(setOf(1, 2) + 3).toList()" to (a + 3).toList(),
                "(setOf(1, 2) - 2).toList()" to (a - 2).toList(),
            ),
        )
    }

    @Test
    fun `MutableSet add answers whether the element was new, and writes reach the caller`() {
        assertKotlinParity(
            listOf(
                "addAnswersNewness()" to listOf(true, false),
                "addAsACondition()" to 1,
                "addAllAnswers()" to true,
                "plusAssignReachesTheCaller()" to 2,
            ),
            prelude =
                """
                fun addAnswersNewness(): List<Boolean> {
                    val s = mutableSetOf<String>()
                    return listOf(s.add("x"), s.add("x"))
                }

                fun addAsACondition(): Int {
                    val s = mutableSetOf<String>()
                    var n = 0
                    if (s.add("x")) n += 1
                    if (s.add("x")) n += 1
                    return n
                }

                fun addAllAnswers(): Boolean {
                    val s = mutableSetOf(1)
                    return s.addAll(listOf(2, 3))
                }

                fun grow(s: MutableSet<Int>) { s += 2 }

                fun plusAssignReachesTheCaller(): Int {
                    val s = mutableSetOf(1)
                    grow(s)
                    return s.size
                }
                """.trimIndent(),
        )
    }

    @Test
    fun `removeAll and retainAll actually change the collection`() {
        // On a Set the Array compact loop was a silent no-op that returned TRUE.
        assertKotlinParity(
            listOf(
                "setRemoveAllCollection()" to listOf("b"),
                "setRemoveAllPredicate()" to listOf("b"),
                "setRetainAllCollection()" to listOf("a"),
                "listRemoveAllCollection()" to listOf(2, 3),
            ),
            prelude =
                """
                fun setRemoveAllCollection(): List<String> {
                    val s = mutableSetOf("a", "b")
                    s.removeAll(listOf("a"))
                    return s.toList()
                }

                fun setRemoveAllPredicate(): List<String> {
                    val s = mutableSetOf("a", "b")
                    s.removeAll { it == "a" }
                    return s.toList()
                }

                fun setRetainAllCollection(): List<String> {
                    val s = mutableSetOf("a", "b")
                    s.retainAll(listOf("a"))
                    return s.toList()
                }

                fun listRemoveAllCollection(): List<Int> {
                    val xs = mutableListOf(1, 2, 3)
                    xs.removeAll(listOf(1))
                    return xs
                }
                """.trimIndent(),
        )
    }

    @Test
    fun `the scope functions bind their receiver exactly once`() {
        assertKotlinParity(
            listOf(
                // `with` had no branch and fell through to a bare call on the RESERVED statement
                // keyword `with`: SyntaxError, which fails the WHOLE file to parse.
                "withOnAnInt()" to 2,
                "withOnACollection()" to 3,
                // `b.run { v }` dropped the receiver entirely and relied on an arrow carrying a
                // rebound `this` — a TypeError under strict mode.
                "runOnAReceiver()" to 7,
                "runMutatesTheReceiver()" to 1,
                // takeIf interpolated the receiver TWICE, so a side-effecting receiver ran twice.
                "takeIfEvaluatesOnce()" to listOf(1, 1),
                "takeUnlessEvaluatesOnce()" to listOf(1, 1),
                // The unparenthesized ternary collapsed under `?.`, answering the RECEIVER.
                "takeIfThenSafeCall()" to 7,
                "takeIfMiss()" to null,
            ),
            prelude =
                """
                class Box(var v: Int)

                var counter = 0
                fun next(): Int { counter += 1; return counter }

                fun withOnAnInt() = with(1) { this + 1 }
                fun withOnACollection() = with(listOf(1, 2, 3)) { this.size }
                fun runOnAReceiver() = Box(7).run { v }
                fun runMutatesTheReceiver(): Int {
                    val b = Box(0)
                    b.run { v = 1 }
                    return b.v
                }
                fun takeIfEvaluatesOnce(): List<Int> {
                    counter = 0
                    val r = next().takeIf { it > 0 }
                    return listOf(r ?: -1, counter)
                }
                fun takeUnlessEvaluatesOnce(): List<Int> {
                    counter = 0
                    val r = next().takeUnless { it < 0 }
                    return listOf(r ?: -1, counter)
                }
                fun takeIfThenSafeCall(): Int? = Box(7).takeIf { it.v > 0 }?.v
                fun takeIfMiss(): Int? = Box(0).takeIf { it.v > 0 }?.v
                """.trimIndent(),
        )
    }

    @Test
    fun `a destructuring lambda parameter binds its components`() {
        // `ps.forEach { (a, b) -> … }` emitted `((_) => …)` and the component names read as FREE
        // identifiers: `ReferenceError: a is not defined`. General to every receiver, not just maps.
        val ps = listOf(1 to 10, 2 to 20)
        assertKotlinParity(
            listOf(
                "listOf(1 to 10, 2 to 20).map { (a, b) -> a + b }" to ps.map { (a, b) -> a + b },
                "listOf(1 to 10, 2 to 20).filter { (a, _) -> a > 1 }.size" to ps.filter { (a, _) -> a > 1 }.size,
                "listOf(1 to 10, 2 to 20).sumOf { (_, b) -> b }" to ps.sumOf { (_, b) -> b },
                "sumViaForEach()" to ps.sumOf { (a, b) -> a + b },
                // Both placeholders must not collide into duplicate bindings.
                "listOf(1 to 10).map { (_, _) -> 1 }" to ps.take(1).map { (_, _) -> 1 },
            ),
            prelude =
                """
                fun sumViaForEach(): Int {
                    var n = 0
                    listOf(1 to 10, 2 to 20).forEach { (a, b) -> n += a + b }
                    return n
                }
                """.trimIndent(),
        )
    }

    @Test
    fun `the preconditions throw the exception Kotlin throws`() {
        assertKotlinParity(
            listOf(
                // A bare `require(x > 0)` was `ReferenceError: require is not defined` — or, under
                // CommonJS, a module load of `true`/`false` that threw MODULE_NOT_FOUND whether the
                // precondition passed or FAILED.
                "requirePasses()" to 1,
                "requireFails()" to true,
                "checkPasses()" to 1,
                "checkFails()" to true,
                "requireNotNullReturnsTheValue()" to 5,
                "requireNotNullFails()" to true,
                "checkNotNullReturnsTheValue()" to 5,
                "requireNotNullEvaluatesOnce()" to listOf(1, 1),
            ),
            // try/catch is written in STATEMENT position: the JS emitter has no lowering for a
            // KtTryExpression used as an expression (`return try { … } catch { … }`), which is an
            // unrelated gap this test must not depend on.
            prelude =
                """
                var counter = 0
                fun next(): Int? { counter += 1; return counter }

                fun requirePasses(): Int { require(1 > 0); return 1 }
                fun requireFails(): Boolean {
                    var threw = false
                    try { require(1 < 0) { "nope" } } catch (e: Exception) { threw = true }
                    return threw
                }
                fun checkPasses(): Int { check(1 > 0); return 1 }
                fun checkFails(): Boolean {
                    var threw = false
                    try { check(1 < 0) } catch (e: Exception) { threw = true }
                    return threw
                }
                fun requireNotNullReturnsTheValue(): Int = requireNotNull(5)
                fun requireNotNullFails(): Boolean {
                    val x: Int? = null
                    var threw = false
                    try { requireNotNull(x) } catch (e: Exception) { threw = true }
                    return threw
                }
                fun checkNotNullReturnsTheValue(): Int = checkNotNull(5)
                fun requireNotNullEvaluatesOnce(): List<Int> {
                    counter = 0
                    val v = requireNotNull(next())
                    return listOf(v, counter)
                }
                """.trimIndent(),
        )
    }

    @Test
    fun `Pair and Triple render one shape from both spellings`() {
        assertKotlinParity(
            listOf(
                // `new Pair(1, 2)` was `ReferenceError: Pair is not defined`, while `1 to 2` was
                // already `[1, 2]` — two spellings of one value disagreeing.
                "Pair(1, 2).first" to Pair(1, 2).first,
                "Pair(1, 2).second" to Pair(1, 2).second,
                "Pair(second = 2, first = 1).first" to Pair(second = 2, first = 1).first,
                "Triple(1, 2, 3).third" to Triple(1, 2, 3).third,
                "Triple(1, 2, 3).first" to Triple(1, 2, 3).first,
                "(1 to 2).component1()" to (1 to 2).component1(),
                "(1 to 2).component2()" to (1 to 2).component2(),
                "Triple(1, 2, 3).component3()" to Triple(1, 2, 3).component3(),
            ),
        )
    }
}
