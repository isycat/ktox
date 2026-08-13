package com.isycat.ktox.js

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The RUNTIME contract of the LIST / ARRAY / SEQUENCE lowerings, EXECUTED under node, with every
 * expected value produced by calling the REAL Kotlin stdlib in this test JVM — the idiom of
 * [JsStringLoweringRuntimeTest] and [JsMapSetRuntimeTest].
 *
 * Emission assertions could not have caught most of what is pinned here. `joinToString(", ", "[", "]")`
 * splatted three arguments into `Array.prototype.join`, which takes ONE, and answered "3, 1, 2";
 * `q.add(1, "b")` emitted `q.push(1, "b")`, so the INDEX became an element; `sorted()` on a
 * `Comparable` data class compared false both ways and left the list in source order; and every
 * Array-shaped lowering aimed at a `KtoxSequence` receiver read a `length` GETTER and then indexed
 * nothing, answering `undefined`. None of them threw.
 */
class JsListRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-list-runtime").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    /** Transpiles for the V8 target — an inline script, no import/require to resolve. */
    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun runNode(script: String) {
        val scriptFile = File(tempDir, "runtime-check.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "the emitted JS did not satisfy the Kotlin contract:\n$output\n\n$script")
    }

    private fun jsString(s: String): String =
        buildString {
            append('"')
            for (c in s) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    else -> append(c)
                }
            }
            append('"')
        }

    private fun jsLiteral(v: Any?): String =
        when (v) {
            null -> "null"
            is String -> jsString(v)
            is Boolean, is Int, is Long -> v.toString()
            is Double -> if (v.isNaN()) "NaN" else v.toString()
            is List<*> -> v.joinToString(", ", "[", "]") { jsLiteral(it) }
            else -> error("no JS literal for ${v::class}")
        }

    /**
     * Transpiles one zero-argument Kotlin function per case and asserts, under node in strict mode,
     * that the emitted JS answers what Kotlin answered.
     */
    private fun assertKotlinParity(
        cases: List<Pair<String, Any?>>,
        prelude: String = "",
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val kotlin =
            prelude + "\n" +
                cases.mapIndexed { i, (expr, _) -> "fun case$i() = $expr" }.joinToString("\n\n")
        val js = transpile(kotlin)
        val sequenceLib =
            checkNotNull(javaClass.getResourceAsStream("/ktox_sequence.js")) { "ktox_sequence.js missing" }
                .bufferedReader()
                .readText()
        val checks =
            cases.mapIndexed { i, (expr, expected) ->
                "assert.deepStrictEqual(case$i(), ${jsLiteral(expected)}, ${jsString(expr)});"
            }.joinToString("\n")
        runNode(
            """
            "use strict";
            const assert = require("node:assert/strict");

            $sequenceLib

            $js

            $checks
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // joinToString — six parameters, read by name
    // -------------------------------------------------------------------------

    @Test
    fun `joinToString honours prefix, postfix, limit, truncated and transform`() {
        val xs = listOf(3, 1, 2)
        assertKotlinParity(
            listOf(
                // Every argument was splatted into Array.prototype.join, which takes ONE: this
                // answered "3, 1, 2" where Kotlin answers "[3, 1, 2]".
                "listOf(3, 1, 2).joinToString(\", \", \"[\", \"]\")" to xs.joinToString(", ", "[", "]"),
                // `prefix = "<"` reached the SEPARATOR slot: "3<1<2".
                "listOf(3, 1, 2).joinToString(prefix = \"<\")" to xs.joinToString(prefix = "<"),
                // `limit = 2` did too: "32122".
                "listOf(3, 1, 2).joinToString(limit = 2)" to xs.joinToString(limit = 2),
                "listOf(3, 1, 2).joinToString(limit = 2, truncated = \"~\")" to
                    xs.joinToString(limit = 2, truncated = "~"),
                "listOf(3, 1, 2).joinToString(postfix = \">\", separator = \"|\")" to
                    xs.joinToString(postfix = ">", separator = "|"),
                // The transform lambda was DROPPED outright: "a, b" where Kotlin answers "A, B".
                "listOf(\"a\", \"b\").joinToString(\", \") { it.uppercase() }" to
                    listOf("a", "b").joinToString(", ") { it.uppercase() },
                "emptyList<Int>().joinToString(\", \", \"[\", \"]\")" to
                    emptyList<Int>().joinToString(", ", "[", "]"),
                "listOf(3, 1, 2).joinToString()" to xs.joinToString(),
            ),
        )
    }

    // -------------------------------------------------------------------------
    // Mutators: the index overloads, and remove as a VALUE
    // -------------------------------------------------------------------------

    @Test
    fun `add and addAll insert at an index when given one`() {
        assertKotlinParity(
            prelude =
                """
                fun addAt(): String {
                    val q = mutableListOf("a", "c")
                    q.add(1, "b")
                    return q.joinToString("|")
                }

                fun addAllAt(): String {
                    val q = mutableListOf("a", "d")
                    q.addAll(1, listOf("b", "c"))
                    return q.joinToString("|")
                }

                fun addPlain(): String {
                    val q = mutableListOf("a")
                    q.add("b")
                    return q.joinToString("|")
                }
                """.trimIndent(),
            cases =
                listOf(
                    // `q.push(1, "b")` made the INDEX an element: "a|c|1|b".
                    "addAt()" to
                        run {
                            val q = mutableListOf("a", "c")
                            q.add(1, "b")
                            q.joinToString("|")
                        },
                    // `q.push(...1, [...])` was `TypeError: number 1 is not iterable`.
                    "addAllAt()" to
                        run {
                            val q = mutableListOf("a", "d")
                            q.addAll(1, listOf("b", "c"))
                            q.joinToString("|")
                        },
                    "addPlain()" to
                        run {
                            val q = mutableListOf("a")
                            q.add("b")
                            q.joinToString("|")
                        },
                ),
        )
    }

    @Test
    fun `remove is an expression carrying Kotlin's Boolean`() {
        assertKotlinParity(
            prelude =
                """
                fun removedFlag(): Boolean {
                    val q = mutableListOf("a", "b")
                    return q.remove("a")
                }

                fun missingFlag(): Boolean {
                    val q = mutableListOf("a")
                    return q.remove("z")
                }

                fun removeInCondition(): String {
                    val q = mutableListOf("a", "b")
                    return if (q.remove("a")) q.joinToString("|") else "not removed"
                }

                fun clearThenSize(): Int {
                    val q = mutableListOf("a", "b")
                    q.clear()
                    return q.size
                }
                """.trimIndent(),
            cases =
                listOf(
                    // `val b = q.remove("a")` emitted `const b = ;` — a LOAD-TIME SyntaxError that
                    // killed the whole module, not one call.
                    "removedFlag()" to true,
                    "missingFlag()" to false,
                    // `if (q.remove(x))` emitted `const __idx` TWICE in one scope (a second
                    // SyntaxError) and performed the removal twice.
                    "removeInCondition()" to "b",
                    "clearThenSize()" to 0,
                ),
        )
    }

    // -------------------------------------------------------------------------
    // Empty receivers and negative counts
    // -------------------------------------------------------------------------

    @Test
    fun `first, last, take and drop report what Kotlin reports`() {
        assertKotlinParity(
            // A `var threw` accumulator, not `try` in EXPRESSION position: the JS emitter rejects
            // KtTryExpression as an expression (out of this surface, reported separately) while the
            // statement form works.
            prelude =
                """
                fun firstOfEmpty(): String {
                    var threw = false
                    try { listOf<Int>().first() } catch (e: Exception) { threw = true }
                    return if (threw) "threw" else "answered"
                }

                fun lastOfEmpty(): String {
                    var threw = false
                    try { listOf<Int>().last() } catch (e: Exception) { threw = true }
                    return if (threw) "threw" else "answered"
                }

                fun firstNoMatch(): String {
                    var threw = false
                    try { listOf(1, 2).first { it > 9 } } catch (e: Exception) { threw = true }
                    return if (threw) "threw" else "answered"
                }

                fun takeNegative(): String {
                    var threw = false
                    try { listOf(3, 1).take(-1) } catch (e: Exception) { threw = true }
                    return if (threw) "threw" else "answered"
                }

                fun dropNegative(): String {
                    var threw = false
                    try { listOf(3, 1).drop(-1) } catch (e: Exception) { threw = true }
                    return if (threw) "threw" else "answered"
                }
                """.trimIndent(),
            cases =
                listOf(
                    // All three answered `undefined`, which then read as a missing property somewhere
                    // else entirely.
                    "firstOfEmpty()" to "threw",
                    "lastOfEmpty()" to "threw",
                    "firstNoMatch()" to "threw",
                    // take(-1) was slice(0, -1) — it dropped the LAST element; drop(-1) was slice(-1),
                    // which KEEPS only the last. Both answered a plausible list.
                    "takeNegative()" to "threw",
                    "dropNegative()" to "threw",
                    // The OrNull family must keep answering null, not undefined.
                    "listOf<Int>().firstOrNull()" to null,
                    "listOf<Int>().lastOrNull()" to null,
                    "listOf(3, 1, 2).getOrNull(9)" to listOf(3, 1, 2).getOrNull(9),
                ),
        )
    }

    // -------------------------------------------------------------------------
    // The members that were in NO registry
    // -------------------------------------------------------------------------

    @Test
    fun `slice, get, getOrElse and the tail-anchored family are lowered`() {
        val xs = listOf(3, 1, 2)
        assertKotlinParity(
            prelude =
                """
                fun getOver(): String {
                    var threw = false
                    try { listOf(3, 1, 2).get(9) } catch (e: Exception) { threw = true }
                    return if (threw) "threw" else "answered"
                }
                """.trimIndent(),
            cases =
                listOf(
                    // `xs.slice(listOf(0, 2))` COLLIDED with Array.prototype.slice, whose
                    // index-collection overload does not exist: it answered [3,1,2] where Kotlin
                    // answers [3,2].
                    //
                    // The RANGE form (`xs.slice(1..2)`) is not covered here: `1..2` in an argument
                    // position lowers to `ktox_rangeTo(1, 2)`, which exists only in the panorama
                    // runtime — a ReferenceError under a plain js target. That is the RANGE surface's
                    // defect, not slice's; the lowering below accepts whatever the range renders to.
                    "listOf(3, 1, 2).slice(listOf(0, 2))" to xs.slice(listOf(0, 2)),
                    "listOf(3, 1, 2).get(1)" to xs[1],
                    "getOver()" to "threw",
                    "listOf(3, 1, 2).getOrElse(0) { -1 }" to xs.getOrElse(0) { -1 },
                    "listOf(3, 1, 2).getOrElse(9) { -1 }" to xs.getOrElse(9) { -1 },
                    // Kotlin passes the INDEX to the default lambda.
                    "listOf(3, 1, 2).getOrElse(9) { it }" to xs.getOrElse(9) { it },
                    "listOf(3, 1, 2).takeLast(2)" to xs.takeLast(2),
                    "listOf(3, 1, 2).takeLast(9)" to xs.takeLast(9),
                    "listOf(3, 1, 2).dropLast(2)" to xs.dropLast(2),
                    "listOf(3, 1, 2).takeLastWhile { it < 3 }" to xs.takeLastWhile { it < 3 },
                    "listOf(3, 1, 2).dropLastWhile { it < 3 }" to xs.dropLastWhile { it < 3 },
                    "listOf(3, 1, 2).asReversed()" to xs.asReversed(),
                    "listOf(3, 1, 2).toTypedArray().size" to xs.toTypedArray().size,
                    "listOf(3, 1, 2).toIntArray().size" to xs.toIntArray().size,
                    "listOf(3, 1, 2).chunked(2)" to xs.chunked(2),
                    "listOf(3, 1, 2).chunked(2) { it.size }" to xs.chunked(2) { it.size },
                    "listOf(3, 1, 2).windowed(2)" to xs.windowed(2),
                    "listOf(3, 1, 2).windowed(size = 2, partialWindows = true)" to
                        xs.windowed(size = 2, partialWindows = true),
                    // zipWithNext had NO js lowering while lua had both the emission and the runtime
                    // helper — ktox rejected it loudly rather than emitting a nil call. The PAIRS are
                    // read by destructuring rather than printed: a ktox tuple is a JS array, so
                    // `Pair.toString()` is not "(3, 1)" here and no probe should imply it is.
                    // The SELECTOR-LESS min/max family: nonexistent Array methods before this.
                    "listOf(3, 1, 2).min()" to xs.min(),
                    "listOf(3, 1, 2).max()" to xs.max(),
                    "listOf(3, 1, 2).minOrNull()" to xs.minOrNull(),
                    "listOf(3, 1, 2).maxOrNull()" to xs.maxOrNull(),
                    "listOf(3, 1, 2).zipWithNext().size" to xs.zipWithNext().size,
                    "listOf(3, 1, 2).zipWithNext().joinToString(\"|\") { (a, b) -> \"\" + a + b }" to
                        xs.zipWithNext().joinToString("|") { (a, b) -> "" + a + b },
                    "listOf(3, 1, 2).zipWithNext { a, b -> b - a }.joinToString(\"|\")" to
                        xs.zipWithNext { a, b -> b - a }.joinToString("|"),
                ),
        )
    }

    // -------------------------------------------------------------------------
    // Factories that were constructor calls
    // -------------------------------------------------------------------------

    @Test
    fun `the sized and typed array factories build the right thing`() {
        assertKotlinParity(
            listOf(
                // `new Array(3, fn)` builds the TWO-element array [3, fn] in JS: no throw, wrong
                // length AND wrong contents.
                "Array(3) { it }.toList()" to Array(3) { it }.toList(),
                "List(3) { it * 2 }" to List(3) { it * 2 },
                "MutableList(2) { it }" to MutableList(2) { it },
                // `new IntArray(3)` was a ReferenceError; the zero fill is Kotlin's, not `undefined`.
                "IntArray(3).toList()" to IntArray(3).toList(),
                "BooleanArray(2).toList()" to BooleanArray(2).toList(),
                "IntArray(3) { it }.toList()" to IntArray(3) { it }.toList(),
                // Bare calls to globals no runtime defines.
                "intArrayOf(1, 2, 3).toList()" to intArrayOf(1, 2, 3).toList(),
                "doubleArrayOf(1.5).size" to doubleArrayOf(1.5).size,
                "arrayOfNulls<Int>(3).size" to arrayOfNulls<Int>(3).size,
                "arrayOfNulls<Int>(2).toList()" to arrayOfNulls<Int>(2).toList(),
            ),
        )
    }

    @Test
    fun `a spread argument splices into a list factory instead of nesting`() {
        assertKotlinParity(
            prelude = "fun spread(a: Array<Int>) = listOf(*a)\nfun mixed(a: Array<Int>) = listOf(0, *a, 9)",
            cases =
                listOf(
                    // `listOf(*arr)` emitted `[arr]` — a ONE-element list holding the array, so the
                    // size was 1 and every index read was wrong from there.
                    "spread(arrayOf(1, 2))" to listOf(*arrayOf(1, 2)),
                    "spread(arrayOf(1, 2)).size" to listOf(*arrayOf(1, 2)).size,
                    "mixed(arrayOf(1, 2))" to listOf(0, *arrayOf(1, 2), 9),
                ),
        )
    }

    // -------------------------------------------------------------------------
    // Sorting a user Comparable, and the comparator factories
    // -------------------------------------------------------------------------

    @Test
    fun `sorted compares through a user compareTo`() {
        assertKotlinParity(
            prelude =
                """
                data class Card(val cost: Int) : Comparable<Card> {
                    override fun compareTo(other: Card): Int = cost - other.cost
                }
                """.trimIndent(),
            cases =
                listOf(
                    // `a < b` is FALSE both ways for two objects, so the comparator answered 0 for
                    // every pair and node left the list in SOURCE order — no throw at all.
                    "listOf(Card(3), Card(1), Card(2)).sorted().map { it.cost }" to
                        listOf(Card(3), Card(1), Card(2)).sorted().map { it.cost },
                    "listOf(Card(3), Card(1), Card(2)).sortedDescending().map { it.cost }" to
                        listOf(Card(3), Card(1), Card(2)).sortedDescending().map { it.cost },
                    "listOf(3, 10, 2).sorted()" to listOf(3, 10, 2).sorted(),
                    "listOf(\"bb\", \"a\", \"ccc\").sortedBy { it.length }" to
                        listOf("bb", "a", "ccc").sortedBy { it.length },
                ),
        )
    }

    data class Card(val cost: Int) : Comparable<Card> {
        override fun compareTo(other: Card): Int = cost - other.cost
    }

    @Test
    fun `compareBy and its family build real three-way comparators`() {
        assertKotlinParity(
            prelude = "data class Row(val a: Int, val b: Int)",
            cases =
                listOf(
                    // `compareBy` was defined nowhere: `ReferenceError: compareBy is not defined`,
                    // while `sortedWith` itself was lowered and correct all along.
                    "listOf(3, 1, 2).sortedWith(compareBy { it })" to
                        listOf(3, 1, 2).sortedWith(compareBy { it }),
                    "listOf(3, 1, 2).sortedWith(compareByDescending { it })" to
                        listOf(3, 1, 2).sortedWith(compareByDescending { it }),
                    "listOf(3, 1, 2).sortedWith(naturalOrder())" to
                        listOf(3, 1, 2).sortedWith(naturalOrder()),
                    "listOf(3, 1, 2).sortedWith(reverseOrder())" to
                        listOf(3, 1, 2).sortedWith(reverseOrder()),
                    // thenBy is a Comparator MEMBER, so the produced value has to carry it.
                    "listOf(Row(1, 2), Row(1, 1), Row(0, 9))" +
                        ".sortedWith(compareBy<Row> { it.a }.thenBy { it.b })" +
                        ".map { it.a * 10 + it.b }" to
                        listOf(Row(1, 2), Row(1, 1), Row(0, 9))
                            .sortedWith(compareBy<Row> { it.a }.thenBy { it.b })
                            .map { it.a * 10 + it.b },
                    "listOf(Row(1, 2), Row(1, 1), Row(0, 9))" +
                        ".sortedWith(compareBy({ it.a }, { it.b }))" +
                        ".map { it.a * 10 + it.b }" to
                        listOf(Row(1, 2), Row(1, 1), Row(0, 9))
                            .sortedWith(compareBy({ it.a }, { it.b }))
                            .map { it.a * 10 + it.b },
                ),
        )
    }

    data class Row(val a: Int, val b: Int)

    // -------------------------------------------------------------------------
    // Sequence receivers — the Array-shaped lowerings that were aimed at them
    // -------------------------------------------------------------------------

    @Test
    fun `a sequence receiver reaches KtoxSequence's own methods`() {
        assertKotlinParity(
            listOf(
                // A KtoxSequence has a `length` GETTER but NO index properties, so `__a[0]` was
                // `undefined` and `__a.length > 0` was true — all four answered undefined.
                "sequenceOf(1, 2, 3).first()" to sequenceOf(1, 2, 3).first(),
                "sequenceOf(1, 2, 3).firstOrNull()" to sequenceOf(1, 2, 3).firstOrNull(),
                "sequenceOf(1, 2, 3).last()" to sequenceOf(1, 2, 3).last(),
                "sequenceOf(1, 2, 3).lastOrNull()" to sequenceOf(1, 2, 3).lastOrNull(),
                // `.includes` / `.findIndex` / `.findLastIndex` are Array method names KtoxSequence
                // does not carry — each was a TypeError at first use.
                "sequenceOf(1, 2, 3).contains(2)" to sequenceOf(1, 2, 3).contains(2),
                "sequenceOf(1, 2, 3).indexOfFirst { it == 2 }" to sequenceOf(1, 2, 3).indexOfFirst { it == 2 },
                "sequenceOf(1, 2, 3).indexOfLast { it < 3 }" to sequenceOf(1, 2, 3).indexOfLast { it < 3 },
                // The *Indexed family got Array's `(element, index)` callback order, so the index
                // parameter bound to the element and the element parameter to `undefined`:
                // mapIndexed answered [NaN, NaN, NaN] and filterIndexed answered [].
                "sequenceOf(1, 2, 3).mapIndexed { i, v -> i * v }.toList()" to
                    sequenceOf(1, 2, 3).mapIndexed { i, v -> i * v }.toList(),
                "sequenceOf(1, 2, 3).filterIndexed { i, _ -> i > 0 }.toList()" to
                    sequenceOf(1, 2, 3).filterIndexed { i, _ -> i > 0 }.toList(),
                // sorted* spread the receiver into an ARRAY, so the result stopped being a Sequence
                // and a lazy continuation died: `.sorted().take(2)` was `arr.take is not a function`.
                "sequenceOf(3, 1, 2).sorted().take(2).toList()" to
                    sequenceOf(3, 1, 2).sorted().take(2).toList(),
                "sequenceOf(3, 1, 2).sortedDescending().toList()" to
                    sequenceOf(3, 1, 2).sortedDescending().toList(),
                "sequenceOf(3, 1, 2).sortedBy { it }.toList()" to
                    sequenceOf(3, 1, 2).sortedBy { it }.toList(),
                "sequenceOf(3, 1, 2).sortedByDescending { it }.toList()" to
                    sequenceOf(3, 1, 2).sortedByDescending { it }.toList(),
                // joinToString lowered to Array.prototype.join, which KtoxSequence has no such
                // method for, AND dropped the transform.
                "sequenceOf(1, 2, 3).joinToString()" to sequenceOf(1, 2, 3).joinToString(),
                "sequenceOf(1, 2, 3).joinToString(prefix = \"[\", postfix = \"]\")" to
                    sequenceOf(1, 2, 3).joinToString(prefix = "[", postfix = "]"),
                "sequenceOf(1, 2, 3).joinToString(\", \") { \"v\" + it }" to
                    sequenceOf(1, 2, 3).joinToString(", ") { "v" + it },
                "sequenceOf(1, 2, 3).any()" to sequenceOf(1, 2, 3).any(),
                "sequenceOf(1, 2, 3).none()" to sequenceOf(1, 2, 3).none(),
                "sequenceOf(1, 2, 3).chunked(2) { it.size }.toList()" to
                    sequenceOf(1, 2, 3).chunked(2) { it.size }.toList(),
                "sequenceOf(1, 2, 3).windowed(size = 2, partialWindows = true).toList()" to
                    sequenceOf(1, 2, 3).windowed(size = 2, partialWindows = true).toList(),
                // generateSequence emitted `ktox_generateSequence(...)`, which NO runtime defined.
                "generateSequence(1) { it + 1 }.take(3).toList()" to
                    generateSequence(1) { it + 1 }.take(3).toList(),
                "generateSequence(1) { if (it < 3) it + 1 else null }.toList()" to
                    generateSequence(1) { if (it < 3) it + 1 else null }.toList(),
                // A Pair sequence's toMap: neither runtime carried it, and neither reject-guard saw
                // it (toMap lives only in MAP_FUNCTIONS).
                "sequenceOf(1 to 2, 3 to 4).toMap().size" to sequenceOf(1 to 2, 3 to 4).toMap().size,
            ),
        )
    }

    /**
     * A TERMINAL leaves the lazy chain, so the next op is a LIST op. `resolvesToSequenceReceiver`
     * walked through any iterable name, so a materialized array was still classified as a sequence and
     * the unlowered-member guard checked the SEQUENCE method list rather than Array's — the exact
     * inversion of #221. `sequenceOf(1,2,3).toList().chunked(2)` emitted a verbatim `chunked` call.
     */
    @Test
    fun `a member after a sequence terminal takes the list path`() {
        assertKotlinParity(
            listOf(
                "sequenceOf(1, 2, 3).toList().chunked(2)" to sequenceOf(1, 2, 3).toList().chunked(2),
                "sequenceOf(1, 2, 3).toList().take(2)" to sequenceOf(1, 2, 3).toList().take(2),
                "sequenceOf(1, 2, 3).toList().distinct()" to sequenceOf(1, 2, 3).toList().distinct(),
                "sequenceOf(1, 2, 3).toList().joinToString(\"|\")" to
                    sequenceOf(1, 2, 3).toList().joinToString("|"),
                "sequenceOf(1, 2, 2).toSet().contains(2)" to sequenceOf(1, 2, 2).toSet().contains(2),
            ),
        )
    }

    // -------------------------------------------------------------------------
    // One Kotlin record, one runtime shape — on a LIST and on a SEQUENCE alike
    // -------------------------------------------------------------------------

    /**
     * `IndexedValue` had TWO runtime shapes. The LIST lowering built a dual-faced `[i, v]` array with
     * `.index`/`.value` attached, while the sequence runtime's `withIndex` built `{index, value}` — and
     * a destructuring lambda parameter ALWAYS emits an ARRAY PATTERN, so
     * `xs.asSequence().withIndex().forEach { (i, v) -> … }` aimed an array pattern at an object and threw
     * `TypeError: object is not iterable` on the FIRST element. Clean JS, no build diagnostic, and in
     * panorama a TypeError abandons the remainder of the script.
     *
     * An emission assertion cannot catch this — the emitted JS was always right. Only EXECUTING the
     * chain against the shipped runtime can, so every case below runs under node and is checked against
     * what the real Kotlin stdlib answers in this JVM. The list spellings sit beside the sequence ones
     * deliberately: the defect was the two paths DISAGREEING, so both are pinned to one answer.
     */
    @Test
    fun `withIndex answers one IndexedValue shape on a list and on a sequence`() {
        assertKotlinParity(
            prelude =
                """
                fun seqForEach(xs: List<String>): String {
                    val out = mutableListOf<String>()
                    xs.asSequence().withIndex().forEach { (i, v) -> out.add("${'$'}i${'$'}v") }
                    return out.joinToString("|")
                }

                fun seqForLoop(xs: List<Int>): Int {
                    var n = 0
                    for ((i, v) in xs.asSequence().withIndex()) n += i * 10 + v
                    return n
                }
                """.trimIndent(),
            cases =
                listOf(
                    // The reported idiom, verbatim: destructured `forEach` over a sequence's withIndex.
                    "seqForEach(listOf(\"a\", \"b\"))" to
                        run {
                            val out = mutableListOf<String>()
                            listOf("a", "b").asSequence().withIndex().forEach { (i, v) -> out.add("$i$v") }
                            out.joinToString("|")
                        },
                    // The for-loop consumer destructures through the same array pattern, and threw too.
                    "seqForLoop(listOf(7, 8))" to
                        run {
                            var n = 0
                            for ((i, v) in listOf(7, 8).asSequence().withIndex()) n += i * 10 + v
                            n
                        },
                    "listOf(7, 8).asSequence().withIndex().map { (i, v) -> i + v }.toList()" to
                        listOf(7, 8).asSequence().withIndex().map { (i, v) -> i + v }.toList(),
                    "sequenceOf(7, 8).withIndex().map { (i, v) -> i + v }.toList()" to
                        sequenceOf(7, 8).withIndex().map { (i, v) -> i + v }.toList(),
                    // …and the NAMED face has to keep resolving: anything already reading `.index` or
                    // `.value` was the ONE spelling that worked before, and must not be traded away.
                    "listOf(7, 8).asSequence().withIndex().map { it.index }.toList()" to
                        listOf(7, 8).asSequence().withIndex().map { it.index }.toList(),
                    "listOf(7, 8).asSequence().withIndex().map { it.value }.toList()" to
                        listOf(7, 8).asSequence().withIndex().map { it.value }.toList(),
                    // The LIST path, pinned to the same answers, because the bug was the disagreement.
                    "listOf(7, 8).withIndex().map { (i, v) -> i + v }" to
                        listOf(7, 8).withIndex().map { (i, v) -> i + v },
                    "listOf(7, 8).withIndex().map { it.index }" to
                        listOf(7, 8).withIndex().map { it.index },
                    "listOf(7, 8).withIndex().map { it.value }" to
                        listOf(7, 8).withIndex().map { it.value },
                ),
        )
    }

    /**
     * The SAME split, one receiver over: `Map.asSequence()` yields `Map.Entry`, and iterating a JS Map
     * yields a BARE `[k, v]` array — so `it.key`, emitted as a verbatim property read, was `undefined`
     * for every element while the LIST-side `entries` lowering attached `.key`/`.value` to that very
     * array, and lua routed the identical Kotlin through `ktox_entryRecord`, which attaches them too.
     * The same source answered three different things across two receivers and two languages.
     */
    @Test
    fun `a map's sequence carries both faces of Map Entry`() {
        val m = mapOf("a" to 1, "b" to 2)
        assertKotlinParity(
            listOf(
                "mapOf(\"a\" to 1, \"b\" to 2).asSequence().map { it.key }.toList()" to
                    m.asSequence().map { it.key }.toList(),
                "mapOf(\"a\" to 1, \"b\" to 2).asSequence().map { it.value }.toList()" to
                    m.asSequence().map { it.value }.toList(),
                // The positional face is what a destructuring consumer reads, and it was the only one
                // that worked — it must survive the fix.
                "mapOf(\"a\" to 1, \"b\" to 2).asSequence().map { (k, v) -> k + v }.toList()" to
                    m.asSequence().map { (k, v) -> k + v }.toList(),
                "mapOf(\"a\" to 1, \"b\" to 2).asSequence().filter { it.value > 1 }.count()" to
                    m.asSequence().filter { it.value > 1 }.count(),
                // The entries spelling reaches the same shape by the LIST lowering; both must agree.
                "mapOf(\"a\" to 1, \"b\" to 2).entries.map { it.key }" to m.entries.map { it.key },
            ),
        )
    }
    @Test
    fun `an *Indexed lambda destructures its ELEMENT`() {
        val pairs = listOf(3 to 1, 5 to 2)
        assertKotlinParity(
            listOf(
                """listOf(3 to 1, 5 to 2).mapIndexed { i, (a, b) -> "${'$'}i:${'$'}{a + b}" }""" to
                    pairs.mapIndexed { i, (a, b) -> "$i:${a + b}" },
            ),
        )
    }
}
