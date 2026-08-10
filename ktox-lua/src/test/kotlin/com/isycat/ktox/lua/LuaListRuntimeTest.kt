package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The RUNTIME contract of the LIST / ARRAY lowerings END TO END — the Kotlin source is TRANSPILED and
 * the emitted lua then EXECUTED under LuaJ, with every expected value produced by calling the REAL
 * Kotlin stdlib in this test JVM. Kotlin parity by construction, not by recollection.
 *
 * Every case here answered something OTHER than Kotlin's answer before the fix, and almost none of
 * them raised: `onEachIndexed` handed the lambda lua's 1-based index, `getOrElse(0)` on a valid index
 * answered the DEFAULT (the MAP helper read the table at the raw 0-based key), `chunked(2) { it.size }`
 * ignored the transform and answered lists where the caller wanted numbers, `average()` on an empty
 * list answered nil where Kotlin answers NaN, and `xs.lastIndex` / `xs.indices` read nil. Emission
 * assertions cannot see any of that, which is why these execute.
 */
class LuaListRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-list-runtime").toFile()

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
            is Double ->
                when {
                    v.isNaN() -> "NaN"
                    v == Math.floor(v) && !v.isInfinite() -> v.toInt().toString()
                    else -> v.toString()
                }
            else -> v.toString()
        }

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
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        for ((i, case) in cases.withIndex()) {
            val (expr, kotlinAnswer) = case
            val raw =
                runCatching { globals.load("return tostring(case$i())", "case.lua").call().tojstring() }
                    .getOrElse { "!! ${it.message}" }
            // lua spells not-a-number "nan"/"-nan" where Kotlin spells it "NaN". Same value, and the
            // whole point of the average() fix is that it IS that value rather than nil.
            val actual = if (raw.lowercase().removePrefix("-") == "nan") "NaN" else raw
            assertEquals(expected(kotlinAnswer), actual, "`$expr` must answer what Kotlin answers\n\n$lua")
        }
    }

    // -------------------------------------------------------------------------
    // 0-based indices — every *Indexed helper hands the lambda KOTLIN's index (#93)
    // -------------------------------------------------------------------------

    @Test
    fun `onEachIndexed and runningReduceIndexed hand the lambda Kotlin's 0-based index`() {
        assertKotlinParity(
            prelude =
                """
                fun seen(): String {
                    val s = mutableListOf<Int>()
                    listOf(7, 8).onEachIndexed { i, _ -> s.add(i) }
                    return s.joinToString("|")
                }
                """.trimIndent(),
            cases =
                listOf(
                    // lua's `i` is 1-based, so this answered "1|2".
                    "seen()" to
                        run {
                            val s = mutableListOf<Int>()
                            listOf(7, 8).onEachIndexed { i, _ -> s.add(i) }
                            s.joinToString("|")
                        },
                    // Arithmetic on the index runs clean on the wrong numbers: [3, 204, 506].
                    "listOf(3, 1, 2).runningReduceIndexed { i, a, b -> i * 100 + a + b }.joinToString(\",\")" to
                        listOf(3, 1, 2).runningReduceIndexed { i, a, b -> i * 100 + a + b }.joinToString(","),
                ),
        )
    }

    // -------------------------------------------------------------------------
    // Empty receivers
    // -------------------------------------------------------------------------

    @Test
    fun `average of an empty collection is NaN, not null`() {
        assertKotlinParity(
            listOf(
                // A nil either dies in arithmetic far from the cause or short-circuits an elvis into
                // a wrong default; NaN compares false against everything, exactly as Kotlin's does.
                "emptyList<Int>().average()" to emptyList<Int>().average(),
                // A whole-number average, so lua's default float formatting cannot be the variable.
                "listOf(1, 2, 3).average()" to listOf(1, 2, 3).average(),
                "(emptyList<Int>().average() != emptyList<Int>().average())" to
                    (emptyList<Int>().average() != emptyList<Int>().average()),
            ),
        )
    }

    @Test
    fun `first and last on an empty collection throw where Kotlin throws`() {
        assertKotlinParity(
            prelude =
                """
                fun firstOfEmpty(): String =
                    try { listOf<Int>().first().toString() } catch (e: NoSuchElementException) { "threw" }

                fun lastOfEmpty(): String =
                    try { listOf<Int>().last().toString() } catch (e: NoSuchElementException) { "threw" }

                fun firstNoMatch(): String =
                    try { listOf(1, 2).first { it > 9 }.toString() } catch (e: NoSuchElementException) { "threw" }
                """.trimIndent(),
            cases =
                listOf(
                    // The no-argument forms returned t[1] / t[n] — nil for an empty table — so the
                    // caller carried a nil away from a call Kotlin never lets return.
                    "firstOfEmpty()" to "threw",
                    "lastOfEmpty()" to "threw",
                    "firstNoMatch()" to "threw",
                    // …and the OrNull twins must keep answering null.
                    "listOf<Int>().firstOrNull()" to listOf<Int>().firstOrNull(),
                    "listOf<Int>().lastOrNull()" to listOf<Int>().lastOrNull(),
                ),
        )
    }

    @Test
    fun `a stdlib throw is typed, so the catch clause the author wrote matches`() {
        assertKotlinParity(
            prelude =
                """
                fun caught(): String =
                    try { listOf<Int>().first().toString() } catch (e: NoSuchElementException) { "caught" }
                """.trimIndent(),
            // A plain string error() is a non-table, which matches no clause except
            // Exception/Throwable — so the handler was SKIPPED and the error escaped past it.
            cases = listOf("caught()" to "caught"),
        )
    }

    // -------------------------------------------------------------------------
    // Counts and bounds
    // -------------------------------------------------------------------------

    @Test
    fun `a negative count and an out-of-range bound report themselves`() {
        assertKotlinParity(
            prelude =
                """
                fun takeNeg(): String =
                    try { listOf(3, 1).take(-1).size.toString() } catch (e: IllegalArgumentException) { "threw" }

                fun dropNeg(): String =
                    try { listOf(3, 1).drop(-1).size.toString() } catch (e: IllegalArgumentException) { "threw" }

                fun subListOver(): String =
                    try { listOf(3, 1, 2).subList(1, 9).size.toString() } catch (e: IndexOutOfBoundsException) { "threw" }

                fun chunkZero(): String =
                    try { listOf(3, 1).chunked(0).size.toString() } catch (e: IllegalArgumentException) { "threw" }
                """.trimIndent(),
            cases =
                listOf(
                    // take(-1) answered {} and drop(-1) built a table whose index 1 was NIL followed
                    // by the elements — `#` on it is undefined from then on.
                    "takeNeg()" to "threw",
                    "dropNeg()" to "threw",
                    // subList CLAMPED with math.min instead of reporting the bad bound.
                    "subListOver()" to "threw",
                    "chunkZero()" to "threw",
                    // In-range stays exactly as it was.
                    "listOf(3, 1, 2).take(2).joinToString(\",\")" to listOf(3, 1, 2).take(2).joinToString(","),
                    "listOf(3, 1, 2).drop(1).joinToString(\",\")" to listOf(3, 1, 2).drop(1).joinToString(","),
                    "listOf(3, 1, 2).subList(1, 3).joinToString(\",\")" to
                        listOf(3, 1, 2).subList(1, 3).joinToString(","),
                ),
        )
    }

    // -------------------------------------------------------------------------
    // joinToString's SIX parameters, read by name
    // -------------------------------------------------------------------------

    @Test
    fun `joinToString honours prefix, postfix, limit, truncated and transform`() {
        val xs = listOf(3, 1, 2)
        assertKotlinParity(
            listOf(
                // The helper took (t, separator, fn), so the prefix landed in the TRANSFORM slot:
                // "attempt to call a string".
                "listOf(3, 1, 2).joinToString(\", \", \"[\", \"]\")" to xs.joinToString(", ", "[", "]"),
                // `limit = 2` reached the SEPARATOR slot and table.concat coerced it: "32122".
                "listOf(3, 1, 2).joinToString(limit = 2)" to xs.joinToString(limit = 2),
                "listOf(3, 1, 2).joinToString(limit = 2, truncated = \"…\")" to
                    xs.joinToString(limit = 2, truncated = "…"),
                "listOf(3, 1, 2).joinToString(prefix = \"<\")" to xs.joinToString(prefix = "<"),
                // Named arguments OUT of declaration order — the reason the slotting reads by name.
                "listOf(3, 1, 2).joinToString(postfix = \">\", separator = \"|\")" to
                    xs.joinToString(postfix = ">", separator = "|"),
                // The trailing lambda always occupies the TRANSFORM slot, whatever else was named.
                "listOf(\"a\", \"b\").joinToString(\", \") { it.uppercase() }" to
                    listOf("a", "b").joinToString(", ") { it.uppercase() },
                "listOf(3, 1, 2).joinToString(\"-\", limit = 2) { (it * 2).toString() }" to
                    xs.joinToString("-", limit = 2) { (it * 2).toString() },
                "emptyList<Int>().joinToString(\", \", \"[\", \"]\")" to
                    emptyList<Int>().joinToString(", ", "[", "]"),
                "listOf(3, 1, 2).joinToString()" to xs.joinToString(),
            ),
        )
    }

    // -------------------------------------------------------------------------
    // chunked / windowed — the transform, and the size contract
    // -------------------------------------------------------------------------

    @Test
    fun `chunked and windowed apply their transform and slot their arguments by name`() {
        val xs = listOf(3, 1, 2)
        assertKotlinParity(
            listOf(
                // The transform was IGNORED: [[3, 1], [2]] where Kotlin answers [2, 1].
                "listOf(3, 1, 2).chunked(2) { it.size }.joinToString(\",\")" to
                    xs.chunked(2) { it.size }.joinToString(","),
                // The transform landed in `step`: "arithmetic on number and function".
                "listOf(3, 1, 2).windowed(2) { it.size }.joinToString(\",\")" to
                    xs.windowed(2) { it.size }.joinToString(","),
                // `partialWindows = true` landed in `step`: "arithmetic on number and boolean".
                "listOf(3, 1, 2).windowed(size = 2, partialWindows = true).size" to
                    xs.windowed(size = 2, partialWindows = true).size,
                "listOf(3, 1, 2).windowed(2, 2).size" to xs.windowed(2, 2).size,
                "listOf(3, 1, 2).chunked(2).size" to xs.chunked(2).size,
            ),
        )
    }

    // -------------------------------------------------------------------------
    // Property reads that had no branch at all
    // -------------------------------------------------------------------------

    @Test
    fun `lastIndex and indices resolve outside a for-header`() {
        val xs = listOf(3, 1, 2)
        assertKotlinParity(
            listOf(
                // Both fell to the plain field default: nil, and then `#nil` the moment anything
                // asked the size. Only the `for (i in xs.indices)` FORM was ever lowered.
                "listOf(3, 1, 2).lastIndex" to xs.lastIndex,
                "listOf(3, 1, 2).indices.count()" to xs.indices.count(),
                "listOf(3, 1, 2).indices.joinToString(\",\")" to xs.indices.joinToString(","),
                "emptyList<Int>().lastIndex" to emptyList<Int>().lastIndex,
                "listOf(3, 1, 2).indices.last()" to xs.indices.last(),
            ),
        )
    }

    // -------------------------------------------------------------------------
    // The index-accessor overloads Map had claimed
    // -------------------------------------------------------------------------

    @Test
    fun `get and getOrElse on a list receiver read by INDEX, not by raw key`() {
        val xs = listOf(3, 1, 2)
        assertKotlinParity(
            prelude =
                """
                fun getOver(): String =
                    try { listOf(3, 1, 2).get(9).toString() } catch (e: IndexOutOfBoundsException) { "threw" }
                """.trimIndent(),
            cases =
                listOf(
                    // `xs.get(1)` emitted `xs:get(1)` — a nil method that ALSO lost the 0→1 shift
                    // the `xs[1]` spelling gets right.
                    "listOf(3, 1, 2).get(0)" to xs[0],
                    "listOf(3, 1, 2).get(2)" to xs[2],
                    "getOver()" to "threw",
                    // getOrElse routed to the MAP helper, which read the table at the raw 0-based
                    // key — so a VALID index answered the default, off by one for the whole list.
                    "listOf(3, 1, 2).getOrElse(0) { -1 }" to xs.getOrElse(0) { -1 },
                    "listOf(3, 1, 2).getOrElse(2) { -1 }" to xs.getOrElse(2) { -1 },
                    "listOf(3, 1, 2).getOrElse(9) { -1 }" to xs.getOrElse(9) { -1 },
                    // Kotlin passes the INDEX to the default lambda.
                    "listOf(3, 1, 2).getOrElse(9) { it }" to xs.getOrElse(9) { it },
                    // The map spelling must be untouched.
                    "mapOf(\"a\" to 1).getOrElse(\"a\") { -1 }" to mapOf("a" to 1).getOrElse("a") { -1 },
                    "mapOf(\"a\" to 1).getOrElse(\"z\") { -1 }" to mapOf("a" to 1).getOrElse("z") { -1 },
                ),
        )
    }

    // -------------------------------------------------------------------------
    // The members that were in NO registry (#234's mechanism, one surface later)
    // -------------------------------------------------------------------------

    @Test
    fun `slice, takeLast, dropLast and the array conversions are lowered`() {
        val xs = listOf(3, 1, 2)
        assertKotlinParity(
            listOf(
                // `slice` reached a nil lua method — and in JS it COLLIDES with Array.prototype.slice,
                // whose end bound is exclusive where Kotlin's IntRange is inclusive.
                "listOf(3, 1, 2).slice(1..2).joinToString(\",\")" to xs.slice(1..2).joinToString(","),
                "listOf(3, 1, 2).slice(listOf(0, 2)).joinToString(\",\")" to
                    xs.slice(listOf(0, 2)).joinToString(","),
                "listOf(3, 1, 2).takeLast(2).joinToString(\",\")" to xs.takeLast(2).joinToString(","),
                "listOf(3, 1, 2).takeLast(9).joinToString(\",\")" to xs.takeLast(9).joinToString(","),
                "listOf(3, 1, 2).dropLast(2).joinToString(\",\")" to xs.dropLast(2).joinToString(","),
                "listOf(3, 1, 2).dropLast(9).joinToString(\",\")" to xs.dropLast(9).joinToString(","),
                "listOf(3, 1, 2).takeLastWhile { it < 3 }.joinToString(\",\")" to
                    xs.takeLastWhile { it < 3 }.joinToString(","),
                "listOf(3, 1, 2).dropLastWhile { it < 3 }.joinToString(\",\")" to
                    xs.dropLastWhile { it < 3 }.joinToString(","),
                "listOf(3, 1, 2).asReversed().joinToString(\",\")" to xs.asReversed().joinToString(","),
                "listOf(3, 1, 2).toTypedArray().size" to xs.toTypedArray().size,
                "listOf(3, 1, 2).toIntArray().joinToString(\",\")" to xs.toIntArray().joinToString(","),
                "listOf(3, 1, 2).containsAll(listOf(1, 2))" to xs.containsAll(listOf(1, 2)),
                "listOf(3, 1, 2).containsAll(listOf(1, 9))" to xs.containsAll(listOf(1, 9)),
                // The 0→1 index conversion has to survive the new fixed return types.
                "listOf(3, 1, 2).takeLast(2)[0]" to xs.takeLast(2)[0],
                "listOf(3, 1, 2).slice(1..2)[0]" to xs.slice(1..2)[0],
            ),
        )
    }

    // -------------------------------------------------------------------------
    // Sorting a user Comparable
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
                    // `a < b` on two tables is "attempt to compare __lt on table and table" in lua,
                    // and silently FALSE both ways in JS (so the sort became a no-op).
                    "listOf(Card(3), Card(1), Card(2)).sorted().joinToString(\",\") { it.cost.toString() }" to
                        listOf(Card(3), Card(1), Card(2)).sorted().joinToString(",") { it.cost.toString() },
                    "listOf(Card(3), Card(1), Card(2)).sortedDescending()" +
                        ".joinToString(\",\") { it.cost.toString() }" to
                        listOf(Card(3), Card(1), Card(2))
                            .sortedDescending()
                            .joinToString(",") { it.cost.toString() },
                    // Numbers and strings must keep working.
                    "listOf(3, 10, 2).sorted().joinToString(\",\")" to listOf(3, 10, 2).sorted().joinToString(","),
                    "listOf(\"b\", \"a\").sorted().joinToString(\",\")" to
                        listOf("b", "a").sorted().joinToString(","),
                ),
        )
    }

    data class Card(val cost: Int) : Comparable<Card> {
        override fun compareTo(other: Card): Int = cost - other.cost
    }

    // -------------------------------------------------------------------------
    // The comparator factories — sortedWith's only idiomatic argument
    // -------------------------------------------------------------------------

    @Test
    fun `compareBy and its family build real three-way comparators`() {
        assertKotlinParity(
            prelude = "data class Row(val a: Int, val b: Int)",
            cases =
                listOf(
                    // compareBy was defined NOWHERE in either runtime: `attempt to call a nil value`
                    // / a JS ReferenceError. sortedWith itself was lowered and correct all along.
                    "listOf(3, 1, 2).sortedWith(compareBy { it }).joinToString(\",\")" to
                        listOf(3, 1, 2).sortedWith(compareBy { it }).joinToString(","),
                    "listOf(3, 1, 2).sortedWith(compareByDescending { it }).joinToString(\",\")" to
                        listOf(3, 1, 2).sortedWith(compareByDescending { it }).joinToString(","),
                    "listOf(3, 1, 2).sortedWith(naturalOrder()).joinToString(\",\")" to
                        listOf(3, 1, 2).sortedWith(naturalOrder()).joinToString(","),
                    "listOf(3, 1, 2).sortedWith(reverseOrder()).joinToString(\",\")" to
                        listOf(3, 1, 2).sortedWith(reverseOrder()).joinToString(","),
                    // thenBy is a Comparator MEMBER, so the produced comparator has to carry it.
                    "listOf(Row(1, 2), Row(1, 1), Row(0, 9))" +
                        ".sortedWith(compareBy<Row> { it.a }.thenBy { it.b })" +
                        ".joinToString(\",\") { \"\${it.a}\${it.b}\" }" to
                        listOf(Row(1, 2), Row(1, 1), Row(0, 9))
                            .sortedWith(compareBy<Row> { it.a }.thenBy { it.b })
                            .joinToString(",") { "${it.a}${it.b}" },
                    // The vararg overload folds left to right.
                    "listOf(Row(1, 2), Row(1, 1), Row(0, 9))" +
                        ".sortedWith(compareBy({ it.a }, { it.b }))" +
                        ".joinToString(\",\") { \"\${it.a}\${it.b}\" }" to
                        listOf(Row(1, 2), Row(1, 1), Row(0, 9))
                            .sortedWith(compareBy({ it.a }, { it.b }))
                            .joinToString(",") { "${it.a}${it.b}" },
                ),
        )
    }

    data class Row(val a: Int, val b: Int)
}
