package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The RUNTIME contract of the String lowerings, executed on V8: every expected value in this
 * file is
 * produced by calling the REAL Kotlin stdlib in the test JVM, so the assertions are Kotlin parity
 * by construction rather than by the author's recollection of the contract.
 *
 * pocket2 KTOX-ISSUES #234: `substringBefore`/`substringAfter`/`remove*` had no lowering and were
 * emitted verbatim, so the shipped panorama build died on
 * `TypeError: unitId.substringBefore is not a function`. Emission alone is not the guarantee though
 * — the missing-delimiter case (no occurrence ⇒ the WHOLE receiver, not "") is what these functions
 * are FOR, and a lowering that returned "" would emit clean JS and be silently wrong. Hence
 * execution.
 */
class JsStringLoweringRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-string-runtime").toFile()

    /** Transpiles [source] for the V8 target — an inline script, no import/require to resolve. */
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
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "the emitted JS did not satisfy the Kotlin contract:\n${result.output}\n\n$script")
    }

    /** A JS literal for a value Kotlin's stdlib produced — the assertion's right-hand side. */
    private fun jsLiteral(v: Any?): String =
        when (v) {
            null -> "null"
            is String -> jsString(v)
            is Char -> jsString(v.toString())
            is Boolean, is Int, is Long, is Double, is Float -> v.toString()
            is CharArray -> v.joinToString(", ", "[", "]") { jsString(it.toString()) }
            is List<*> -> v.joinToString(", ", "[", "]") { jsLiteral(it) }
            else -> error("no JS literal for ${v::class}")
        }

    private fun jsString(s: String): String =
        buildString {
            append('"')
            for (c in s) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(c)
                }
            }
            append('"')
        }

    /**
     * Transpiles one zero-argument Kotlin function per case and asserts, on V8, that the
     * emitted JS answers what Kotlin answered. [cases] pairs the Kotlin EXPRESSION SOURCE with the
     * value the same expression produced in this JVM.
     */
    private fun assertKotlinParity(cases: List<Pair<String, Any?>>) {
        val kotlin =
            cases.mapIndexed { i, (expr, _) -> "fun case$i() = $expr" }.joinToString("\n\n")
        val js = transpile(kotlin)
        val checks =
            cases.mapIndexed { i, (expr, expected) ->
                "assert.deepStrictEqual(case$i(), ${jsLiteral(expected)}, ${jsString(expr)});"
            }.joinToString("\n")
        // The runtime every emitted program carries, as JsListRuntimeTest's probe loads it: a String's toDouble is read
        // by it (ktox_parseDouble), not inline.
        runNode(
            """
            "use strict";
            const assert = require("node:assert/strict");

            ${KtoxJsRuntime.lib}

            $js

            $checks
            """.trimIndent(),
        )
    }

    // ── substringBefore / substringBeforeLast ──────────────────────────────────────────────

    @Test
    fun `substringBefore matches Kotlin, missing delimiter included`() {
        val s = "npc_dota_hero_antimage_mega"
        assertKotlinParity(
            listOf(
                """"$s".substringBefore("_")""" to s.substringBefore("_"),
                """"$s".substringBefore('_')""" to s.substringBefore('_'),
                // THE contract: no occurrence ⇒ the whole receiver, not "".
                """"$s".substringBefore("zzz")""" to s.substringBefore("zzz"),
                """"$s".substringBefore('z')""" to s.substringBefore('z'),
                """"$s".substringBefore("zzz", "none")""" to s.substringBefore("zzz", "none"),
                """"$s".substringBefore('z', "none")""" to s.substringBefore('z', "none"),
                // A delimiter at index 0 is found, so the answer is "" — NOT the missing case.
                """"$s".substringBefore("npc", "none")""" to s.substringBefore("npc", "none"),
                """"$s".substringBefore("")""" to s.substringBefore(""),
                """"".substringBefore("_")""" to "".substringBefore("_"),
                """"".substringBefore("_", "none")""" to "".substringBefore("_", "none"),
                // Named arguments must land in their own slots, in either order.
                """"$s".substringBefore(delimiter = "zzz", missingDelimiterValue = "none")""" to
                    s.substringBefore(delimiter = "zzz", missingDelimiterValue = "none"),
                """"$s".substringBefore(missingDelimiterValue = "none", delimiter = "zzz")""" to
                    s.substringBefore(missingDelimiterValue = "none", delimiter = "zzz"),
            ),
        )
    }

    @Test
    fun `substringBeforeLast takes the LAST occurrence`() {
        val s = "npc_dota_hero_antimage_mega"
        assertKotlinParity(
            listOf(
                """"$s".substringBeforeLast("_")""" to s.substringBeforeLast("_"),
                """"$s".substringBeforeLast('_')""" to s.substringBeforeLast('_'),
                """"$s".substringBeforeLast("_hero_")""" to s.substringBeforeLast("_hero_"),
                """"$s".substringBeforeLast("zzz")""" to s.substringBeforeLast("zzz"),
                """"$s".substringBeforeLast("zzz", "none")""" to s.substringBeforeLast("zzz", "none"),
                """"$s".substringBeforeLast('z', "none")""" to s.substringBeforeLast('z', "none"),
                // Kotlin's lastIndexOf searches back from lastIndex: an empty delimiter last occurs at length - 1, and
                // not at all in an empty receiver.
                """"$s".substringBeforeLast("")""" to s.substringBeforeLast(""),
                """"".substringBeforeLast("", "none")""" to "".substringBeforeLast("", "none"),
            ),
        )
    }

    // ── substringAfter / substringAfterLast ────────────────────────────────────────────────

    @Test
    fun `substringAfter takes everything after the FIRST occurrence`() {
        val s = "npc_dota_hero_antimage_mega"
        assertKotlinParity(
            listOf(
                """"$s".substringAfter("_")""" to s.substringAfter("_"),
                """"$s".substringAfter('_')""" to s.substringAfter('_'),
                // A multi-char delimiter is skipped by its OWN length, not by one.
                """"$s".substringAfter("dota_")""" to s.substringAfter("dota_"),
                """"$s".substringAfter("_mega")""" to s.substringAfter("_mega"),
                """"$s".substringAfter("zzz")""" to s.substringAfter("zzz"),
                """"$s".substringAfter('z')""" to s.substringAfter('z'),
                """"$s".substringAfter("zzz", "none")""" to s.substringAfter("zzz", "none"),
                """"$s".substringAfter('z', "none")""" to s.substringAfter('z', "none"),
                """"$s".substringAfter("")""" to s.substringAfter(""),
                """"".substringAfter("_", "none")""" to "".substringAfter("_", "none"),
            ),
        )
    }

    @Test
    fun `substringAfterLast takes everything after the LAST occurrence`() {
        val s = "npc_dota_hero_antimage_mega"
        assertKotlinParity(
            listOf(
                """"$s".substringAfterLast("_")""" to s.substringAfterLast("_"),
                """"$s".substringAfterLast('_')""" to s.substringAfterLast('_'),
                """"$s".substringAfterLast("_hero_")""" to s.substringAfterLast("_hero_"),
                """"$s".substringAfterLast("zzz")""" to s.substringAfterLast("zzz"),
                """"$s".substringAfterLast("zzz", "none")""" to s.substringAfterLast("zzz", "none"),
                """"$s".substringAfterLast('z', "none")""" to s.substringAfterLast('z', "none"),
                // Kotlin's lastIndexOf searches back from lastIndex: an empty delimiter last occurs at length - 1, and
                // not at all in an empty receiver.
                """"$s".substringAfterLast("")""" to s.substringAfterLast(""),
                """"".substringAfterLast("", "none")""" to "".substringAfterLast("", "none"),
            ),
        )
    }

    // ── removePrefix / removeSuffix / removeSurrounding ────────────────────────────────────

    @Test
    fun `removePrefix and removeSuffix return the receiver when the affix is absent`() {
        val s = "npc_dota_hero_antimage_mega"
        assertKotlinParity(
            listOf(
                """"$s".removePrefix("npc_")""" to s.removePrefix("npc_"),
                """"$s".removePrefix("zzz")""" to s.removePrefix("zzz"),
                """"$s".removePrefix("")""" to s.removePrefix(""),
                """"$s".removePrefix("$s")""" to s.removePrefix(s),
                """"$s".removeSuffix("_mega")""" to s.removeSuffix("_mega"),
                """"$s".removeSuffix("zzz")""" to s.removeSuffix("zzz"),
                """"$s".removeSuffix("")""" to s.removeSuffix(""),
                """"$s".removeSuffix("$s")""" to s.removeSuffix(s),
                """"".removeSuffix("_")""" to "".removeSuffix("_"),
            ),
        )
    }

    @Test
    fun `removeSurrounding needs BOTH ends and a receiver long enough to hold them`() {
        assertKotlinParity(
            listOf(
                """"'quoted'".removeSurrounding("'")""" to "'quoted'".removeSurrounding("'"),
                // One end only — unchanged.
                """"'half".removeSurrounding("'")""" to "'half".removeSurrounding("'"),
                """"half'".removeSurrounding("'")""" to "half'".removeSurrounding("'"),
                // The length rule: one "'" cannot be both ends of itself.
                """"'".removeSurrounding("'")""" to "'".removeSurrounding("'"),
                """"''".removeSurrounding("'")""" to "''".removeSurrounding("'"),
                """"[x]".removeSurrounding("[", "]")""" to "[x]".removeSurrounding("[", "]"),
                """"[x".removeSurrounding("[", "]")""" to "[x".removeSurrounding("[", "]"),
                """"x]".removeSurrounding("[", "]")""" to "x]".removeSurrounding("[", "]"),
                """"[]".removeSurrounding("[", "]")""" to "[]".removeSurrounding("[", "]"),
                """"".removeSurrounding("[", "]")""" to "".removeSurrounding("[", "]"),
                """"abc".removeSurrounding("")""" to "abc".removeSurrounding(""),
            ),
        )
    }

    // ── the rest of the silent-passthrough family found by the same audit ──────────────────

    @Test
    fun `blank, lines and the OrNull parsers match Kotlin`() {
        assertKotlinParity(
            listOf(
                """"  \t ".isBlank()""" to "  \t ".isBlank(),
                """"a".isBlank()""" to "a".isBlank(),
                """"".isBlank()""" to "".isBlank(),
                """"  ".isNotBlank()""" to "  ".isNotBlank(),
                """"a".isNotBlank()""" to "a".isNotBlank(),
                """"a\nb\r\nc\rd".lines()""" to "a\nb\r\nc\rd".lines(),
                """"a".lines()""" to "a".lines(),
                """"12".toIntOrNull()""" to "12".toIntOrNull(),
                """"-7".toIntOrNull()""" to "-7".toIntOrNull(),
                """"12abc".toIntOrNull()""" to "12abc".toIntOrNull(),
                """"".toIntOrNull()""" to "".toIntOrNull(),
                """" 1".toIntOrNull()""" to " 1".toIntOrNull(),
                """"1.5".toIntOrNull()""" to "1.5".toIntOrNull(),
                """"1.5".toDoubleOrNull()""" to "1.5".toDoubleOrNull(),
                """"x".toDoubleOrNull()""" to "x".toDoubleOrNull(),
                """"".toDoubleOrNull()""" to "".toDoubleOrNull(),
                """"TRUE".toBoolean()""" to "TRUE".toBoolean(),
                """"true".toBoolean()""" to "true".toBoolean(),
                """"yes".toBoolean()""" to "yes".toBoolean(),
                """"a_b_c".replaceFirst("_", "-")""" to "a_b_c".replaceFirst("_", "-"),
                """"a_b_c".replaceFirst("z", "-")""" to "a_b_c".replaceFirst("z", "-"),
                """"npc_dota_hero_axe".commonPrefixWith("npc_dota_hero_antimage")""" to
                    "npc_dota_hero_axe".commonPrefixWith("npc_dota_hero_antimage"),
                """"abc".commonPrefixWith("xyz")""" to "abc".commonPrefixWith("xyz"),
                """"hero_axe".commonSuffixWith("npc_axe")""" to "hero_axe".commonSuffixWith("npc_axe"),
                """"abc".commonSuffixWith("xyz")""" to "abc".commonSuffixWith("xyz"),
                """"abc".toCharArray()""" to "abc".toCharArray(),
            ),
        )
    }

    @Test
    fun `trimIndent and trimMargin match Kotlin`() {
        val indented = "\n    a\n      b\n    "
        val margined = "\n    |a\n    |b\n    "
        val custom = "\n    >a\n    b\n    "
        assertKotlinParity(
            listOf(
                """"\n    a\n      b\n    ".trimIndent()""" to indented.trimIndent(),
                """"one line".trimIndent()""" to "one line".trimIndent(),
                """"\n    |a\n    |b\n    ".trimMargin()""" to margined.trimMargin(),
                """"\n    >a\n    b\n    ".trimMargin(">")""" to custom.trimMargin(">"),
            ),
        )
    }

    // ── single evaluation ──────────────────────────────────────────────────────────────────

    @Test
    fun `a side-effecting receiver is evaluated exactly once`() {
        val js =
            transpile(
                """
                var calls = 0

                fun next(): String {
                    calls = calls + 1
                    return "a_b_c"
                }

                fun before(): String = next().substringBefore("_")

                fun after(): String = next().substringAfter("_")

                fun beforeLast(): String = next().substringBeforeLast("_")

                fun afterLast(): String = next().substringAfterLast("_")

                fun missing(): String = next().substringAfter("zzz")

                fun prefix(): String = next().removePrefix("a_")

                fun surrounding(): String = next().removeSurrounding("a", "c")

                fun callCount(): Int = calls
                """,
            )
        runNode(
            """
            "use strict";
            const assert = require("node:assert/strict");

            $js

            assert.strictEqual(before(), "a");
            assert.strictEqual(after(), "b_c");
            assert.strictEqual(beforeLast(), "a_b");
            assert.strictEqual(afterLast(), "c");
            // The missing-delimiter answer IS the receiver — and the receiver ran once.
            assert.strictEqual(missing(), "a_b_c");
            assert.strictEqual(prefix(), "b_c");
            assert.strictEqual(surrounding(), "_b_");
            assert.strictEqual(callCount(), 7, "each lowering must evaluate its receiver exactly once");
            """.trimIndent(),
        )
    }
}
