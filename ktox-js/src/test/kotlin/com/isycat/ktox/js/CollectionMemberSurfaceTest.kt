package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * THE member-surface guarantee: a Kotlin collection member is either LOWERED or REJECTED — never
 * emitted verbatim onto a JS array that has no such method.
 *
 * `MutableList<T>` lowers to a bare JS array. A member with no lowering used to fall through to a
 * plain method call, which parses clean and is a `TypeError` the first time it runs — and panorama
 * abandons the whole script on an uncaught throw, so `queue.removeAt is not a function` took out
 * the panel AND its caller (KTOX-ISSUES #221). The check that was supposed to catch this accepted
 * the UNION of Array.prototype and KtoxSequence.prototype, so every sequence-only name sailed
 * through on a list receiver.
 *
 * A member that reaches runtime undefined is the worst outcome available, so this test asserts the
 * invariant for every member rather than the output of each: whatever the emitter does, the one
 * thing it may not do is hand the name to an array that does not carry it.
 */
class CollectionMemberSurfaceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-collection-surface").toFile()

    /** Exactly what `Array.prototype` carries — the only names a list receiver may be handed. */
    private val arrayPrototype =
        setOf(
            "at", "concat", "copyWithin", "entries", "every", "fill", "filter", "find", "findIndex",
            "findLast", "findLastIndex", "flat", "flatMap", "forEach", "includes", "indexOf", "join",
            "keys", "lastIndexOf", "map", "pop", "push", "reduce", "reduceRight", "reverse", "shift",
            "slice", "some", "sort", "splice", "toString", "unshift", "values",
        )

    private fun transpile(body: String): String {
        val transpiler = KotlinToJsTranspiler()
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

    /** Every in-place mutator plus every sequence-only read that a list receiver can reach. */
    private val calls: List<Pair<String, String>> =
        listOf(
            // MutableList / MutableCollection mutators — the #220/#221 family.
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
            "sortWith" to "q.sortWith(compareBy { t -> t.n })",
            "reverse" to "q.reverse()",
            "shuffle" to "q.shuffle()",
            "fill" to "q.fill(Toast(\"a\", 1))",
            "removeIf" to "q.removeIf { t -> t.n == 1 }",
            // Sequence-only reads: real methods, wrong prototype.
            "drop" to "val r = q.drop(1)",
            "take" to "val r = q.take(1)",
            "dropWhile" to "val r = q.dropWhile { t -> t.n == 1 }",
            "takeWhile" to "val r = q.takeWhile { t -> t.n == 1 }",
            "chunked" to "val r = q.chunked(2)",
            "windowed" to "val r = q.windowed(2)",
            "distinct" to "val r = q.distinct()",
            "distinctBy" to "val r = q.distinctBy { t -> t.n }",
            "partition" to "val r = q.partition { t -> t.n == 1 }",
            "zipWithNext" to "val r = q.zipWithNext()",
            "withIndex" to "val r = q.withIndex()",
            "flatten" to "val r = listOf(q).flatten()",
            "associateBy" to "val r = q.associateBy { t -> t.id }",
            "groupBy" to "val r = q.groupBy { t -> t.id }",
            "sumOf" to "val r = q.sumOf { t -> t.n }",
            "fold" to "val r = q.fold(0) { a, t -> a + t.n }",
            "onEach" to "val r = q.onEach { t -> t.n }",
            "shuffled" to "val r = q.shuffled()",
            "single" to "val r = q.single()",
            "elementAt" to "val r = q.elementAt(0)",
            "requireNoNulls" to "val r = q.requireNoNulls()",
            "ifEmpty" to "val r = q.ifEmpty { listOf() }",
            // MutableMap mutators.
            "put" to "m.put(\"a\", 1)",
            "putAll" to "m.putAll(mapOf())",
            "getOrPut" to "val r = m.getOrPut(\"a\") { 1 }",
        )

    @Test
    fun `no collection member is emitted verbatim onto a JS array`() {
        val verbatim = mutableListOf<String>()
        val lowered = mutableListOf<String>()
        val rejected = mutableListOf<String>()
        for ((member, body) in calls) {
            try {
                val js = transpile(body)
                // The receiver is the parameter `q` (or `m`) — a bare array/Map at runtime.
                val emittedRaw =
                    Regex("""\b[qm]\.$member\(""").containsMatchIn(js)
                if (emittedRaw && member !in arrayPrototype) {
                    verbatim += "$member -> ${Regex("""[^\n]*\b[qm]\.$member\([^\n]*""").find(js)?.value?.trim()}"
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
            "these reached a JS array verbatim and are a TypeError at first use — lower them or " +
                "reject them by name:\n" + verbatim.joinToString("\n") { "  $it" },
        )
        // Not a vacuous pass: the table must actually reach a lowering. None of its members is rejected any more.
        assertTrue(lowered.isNotEmpty(), "expected lowered members, and ${rejected.size} were rejected")
    }

    @Test
    fun `the members pocket2 needed are lowered, not merely rejected`() {
        // #220/#221 came from ordinary UI code. Rejecting these would be honest but useless.
        val expectations =
            mapOf(
                "q.removeAt(0)" to "q.splice(0, 1)[0]",
                // take/drop carry Kotlin's `require(n >= 0)` now, so the slice sits inside a guard
                // IIFE: `slice(0, -1)` drops the LAST element and `slice(-1)` keeps only it, so a
                // negative count used to answer a plausible list where Kotlin throws.
                "val r = q.drop(1)" to "return __a.slice(__n);",
                "val r = q.take(2)" to "return __a.slice(0, __n);",
            )
        for ((source, expected) in expectations) {
            val js = transpile(source)
            assertTrue(expected in js, "`$source` must lower to `$expected`, got:\n$js")
        }
        // removeAll mutates IN PLACE and answers Kotlin's Boolean — a filter-and-reassign cannot
        // stand in, because the caller holds the same array.
        val removeAll = transpile("q.removeAll { t -> t.n == 1 }")
        assertTrue("__a.length = __w" in removeAll, "removeAll must compact in place:\n$removeAll")
        assertTrue("q.removeAll(" !in removeAll, "removeAll must not survive as a method call:\n$removeAll")
    }

    @Test
    fun `a sequence's take is the runtime library's`() {
        // The mirror of the bug: a sequence is no array, so the array lowering must not follow a sequence receiver. Its
        // functions are the runtime library's, written in Kotlin.
        val js = transpile("val r = q.asSequence().take(2).toList()")
        assertTrue("Sequence_N_ext_take(" in js, "a sequence's take is the library's:\n$js")
        assertTrue(".slice(0, 2)" !in js, "the Array lowering must not reach a sequence:\n$js")
    }
}
