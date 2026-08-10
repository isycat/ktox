package com.isycat.ktox.js

import com.isycat.ktox.core.KotlinMetadata
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A STANDING GUARD that every member call on a SEQUENCE receiver names a method `KtoxSequence` actually
 * carries — the method list read out of the shipped `ktox_sequence.js`, in the shape of
 * [JsStringMemberSurfaceTest] reading the real JS String prototype.
 *
 * WHY THIS SHAPE. `JsExpressionTranspiler`'s stdlib `when` is keyed on the NAME only, and
 * `receiverIsSequence` was consulted by exactly two branches. Every other branch rendered an
 * ARRAY-shaped lowering onto whatever the receiver was, and a `KtoxSequence` is not an array: it has a
 * `length` GETTER but no index properties, so `first()` answered `undefined` rather than throwing;
 * `mapIndexed` got Array's `(element, index)` callback order and answered `[NaN, NaN, NaN]`;
 * `contains`/`indexOfFirst`/`indexOfLast` emitted `includes`/`findIndex`/`findLastIndex`, which the
 * prototype does not carry; and `sorted()` spread the receiver into an array, so the result stopped
 * being a Sequence and `.sorted().take(2)` was `arr.take is not a function`.
 *
 * A method name that is emitted onto a sequence and absent from the runtime is exactly that class of
 * defect, and this catches it at BUILD time.
 */
class JsSequenceMemberSurfaceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-seq-surface").toFile()

    private fun transpile(body: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(body.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    /** What `KtoxSequence.prototype` actually carries, read from the shipped runtime. */
    private val sequenceMethods: Set<String> by lazy {
        val text =
            checkNotNull(javaClass.getResourceAsStream("/ktox_sequence.js")) {
                "ktox_sequence.js is missing from the transpiler's resources"
            }.bufferedReader().readText()
        Regex("""^\s{4}(?:static\s+)?([A-Za-z]\w*)\s*\(""", RegexOption.MULTILINE)
            .findAll(text)
            .map { it.groupValues[1] }
            .toSet()
            .minus(setOf("if", "for", "while", "return", "constructor", "function"))
    }

    /**
     * One snippet per sequence-receiver spelling. Deliberately the members whose Array lowering LOOKED
     * fine — these are the ones that shipped wrong rather than failing the build.
     */
    private val calls: List<Pair<String, String>> =
        listOf(
            "first" to "s.first()",
            "firstOrNull" to "s.firstOrNull()",
            "last" to "s.last()",
            "lastOrNull" to "s.lastOrNull()",
            "contains" to "s.contains(1)",
            "indexOfFirst" to "s.indexOfFirst { it > 0 }",
            "indexOfLast" to "s.indexOfLast { it > 0 }",
            "mapIndexed" to "s.mapIndexed { i, v -> i + v }.toList()",
            "filterIndexed" to "s.filterIndexed { i, _ -> i > 0 }.toList()",
            "forEachIndexed" to "s.forEachIndexed { i, v -> println(i + v) }",
            "onEachIndexed" to "s.onEachIndexed { i, v -> println(i + v) }.toList()",
            "onEach" to "s.onEach { println(it) }.toList()",
            "sorted" to "s.sorted().toList()",
            "sortedDescending" to "s.sortedDescending().toList()",
            "sortedBy" to "s.sortedBy { it }.toList()",
            "sortedByDescending" to "s.sortedByDescending { it }.toList()",
            "joinToString" to "s.joinToString(\", \")",
            "any" to "s.any()",
            "none" to "s.none()",
            "chunked" to "s.chunked(2).toList()",
            "windowed" to "s.windowed(2).toList()",
            "withIndex" to "s.withIndex().toList()",
            "toMap" to "s.map { it to it }.toMap()",
            "take" to "s.take(1).toList()",
            "drop" to "s.drop(1).toList()",
        )

    @Test
    fun `every member emitted on a sequence receiver exists on KtoxSequence`() {
        assertTrue(
            sequenceMethods.size > 40,
            "the KtoxSequence method list did not parse out of ktox_sequence.js — this guard would " +
                "pass VACUOUSLY (found ${sequenceMethods.size} names)",
        )
        val missing = mutableListOf<String>()
        for ((member, body) in calls) {
            val js = transpile("fun test(s: Sequence<Int>) = $body")
            // Every method call made ON the sequence value. The receiver renders as the parameter `s`,
            // so a call directly on it is `s.<name>(`; anything else in the emission belongs to a
            // materialized intermediate and is not this test's question.
            for (match in Regex("""\bs\.([A-Za-z]\w*)\(""").findAll(js)) {
                val name = match.groupValues[1]
                if (name !in sequenceMethods) missing += "$member -> s.$name(  [emitted: ${js.trim()}]"
            }
        }
        assertTrue(
            missing.isEmpty(),
            "these names are emitted onto a KtoxSequence and are NOT on its prototype — clean JS, and a " +
                "TypeError the first time it runs, which in panorama abandons the rest of the script:\n" +
                missing.joinToString("\n") { "  $it" },
        )
    }

    /**
     * The LAZY/TERMINAL split, from the emitter's side. A receiver whose outermost selector is a
     * TERMINAL has left the chain, so the next member must take the ARRAY path — `resolvesToSequenceReceiver`
     * walked through any iterable name, so a materialized array was classified as a sequence and the
     * unlowered-member guard checked the SEQUENCE method list rather than Array's (the #221 inversion).
     */
    @Test
    fun `a member after a terminal is not emitted as a sequence method`() {
        for (terminal in listOf("toList()", "toSet()", "toMutableList()")) {
            val js = transpile("fun test() = sequenceOf(1, 2, 3).$terminal.take(2)")
            assertTrue(
                ").take(2)" !in js,
                "`$terminal` materializes, so `.take(2)` must take the ARRAY path, not KtoxSequence's:\n$js",
            )
        }
    }

    /** Core owns the split, so both emitters read one answer — the golden rule. */
    @Test
    fun `the lazy set never claims a terminal`() {
        val terminals =
            setOf(
                "toList", "toMutableList", "toSet", "toMutableSet", "toMap", "toHashSet",
                "asIterable", "joinToString", "groupBy", "associate", "associateBy", "associateWith",
                "partition", "unzip", "count", "sum", "sumOf", "average", "first", "last", "single",
                "any", "all", "none", "contains", "fold", "reduce", "forEach", "forEachIndexed",
                "indexOf", "elementAt", "maxOrNull", "minOrNull",
            )
        val overlap = KotlinMetadata.SEQUENCE_LAZY_FUNCTIONS.intersect(terminals)
        assertTrue(
            overlap.isEmpty(),
            "these are TERMINALS and must not be in SEQUENCE_LAZY_FUNCTIONS — a chain walker that " +
                "continues through them classifies a materialized List as a Sequence:\n" +
                overlap.joinToString(", "),
        )
    }
}
