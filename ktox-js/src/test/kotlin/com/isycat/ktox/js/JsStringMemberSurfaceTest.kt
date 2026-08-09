package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * THE String member-surface guarantee, the sibling of [CollectionMemberSurfaceTest]: a Kotlin String
 * member is either LOWERED or REJECTED — never emitted verbatim onto a JS string that has no such
 * method.
 *
 * A Kotlin `String` lowers to a bare JS string. The `substringBefore`/`substringAfter`/`remove*`
 * family had no lowering at all, so the call fell through to a plain method call: `kotlinc`
 * type-checks it, the build is green, and `unitId.substringBefore("_mega")` is
 * `TypeError: unitId.substringBefore is not a function` the first time it runs — which in panorama
 * abandons the rest of the script, taking the panel and its caller with it (pocket2 KTOX-ISSUES
 * #234, found in a shipped build).
 *
 * The invariant is asserted per member rather than the output of each: whatever the emitter does,
 * the one thing it may not do is hand the name to a string that does not carry it.
 */
class JsStringMemberSurfaceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-string-surface").toFile()

    /**
     * Exactly what `String.prototype` carries — the only names a string receiver may be handed
     * verbatim. Kotlin's `padStart`/`padEnd`/`repeat` are on this list on purpose: JS spells them
     * the same way with the same meaning (a Kotlin Char lowers to a one-char JS string, which is
     * exactly what `padStart`'s pad argument wants), so passthrough IS their lowering.
     */
    private val stringPrototype =
        setOf(
            "at", "charAt", "charCodeAt", "codePointAt", "concat", "endsWith", "includes",
            "indexOf", "isWellFormed", "lastIndexOf", "localeCompare", "match", "matchAll",
            "normalize", "padEnd", "padStart", "repeat", "replace", "replaceAll", "search",
            "slice", "split", "startsWith", "substr", "substring", "toLocaleLowerCase",
            "toLocaleUpperCase", "toLowerCase", "toString", "toUpperCase", "toWellFormed",
            "trim", "trimEnd", "trimStart", "valueOf",
        )

    private fun transpile(body: String): String {
        val transpiler = KotlinToJsTranspiler()
        try {
            val file =
                File(tempDir, "Test.kt").apply {
                    writeText(
                        """
                        class Panel {
                            fun run(s: String, t: String, n: Int) {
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

    /** Every String member this emitter claims to support, keyed by the member name. */
    private val calls: List<Pair<String, String>> =
        listOf(
            // The #234 family — the missing-delimiter contract is the whole point of these.
            "substringBefore" to """val r = s.substringBefore("_mega")""",
            "substringBefore" to """val r = s.substringBefore('_')""",
            "substringBefore" to """val r = s.substringBefore("_mega", "none")""",
            "substringBeforeLast" to """val r = s.substringBeforeLast("_")""",
            "substringAfter" to """val r = s.substringAfter("_")""",
            "substringAfter" to """val r = s.substringAfter('_', "none")""",
            "substringAfterLast" to """val r = s.substringAfterLast("_")""",
            "removePrefix" to """val r = s.removePrefix("npc_")""",
            "removeSuffix" to """val r = s.removeSuffix("_mega")""",
            "removeSurrounding" to """val r = s.removeSurrounding("\"")""",
            "removeSurrounding" to """val r = s.removeSurrounding("[", "]")""",
            // Same silent-passthrough state, found by the same audit.
            "isBlank" to "val r = s.isBlank()",
            "isNotBlank" to "val r = s.isNotBlank()",
            "lines" to "val r = s.lines()",
            "toIntOrNull" to "val r = s.toIntOrNull()",
            "toLongOrNull" to "val r = s.toLongOrNull()",
            "toDoubleOrNull" to "val r = s.toDoubleOrNull()",
            "toFloatOrNull" to "val r = s.toFloatOrNull()",
            "toBoolean" to "val r = s.toBoolean()",
            "replaceFirst" to """val r = s.replaceFirst("a", "b")""",
            "commonPrefixWith" to "val r = s.commonPrefixWith(t)",
            "commonSuffixWith" to "val r = s.commonSuffixWith(t)",
            "toCharArray" to "val r = s.toCharArray()",
            "trimIndent" to "val r = s.trimIndent()",
            "trimMargin" to "val r = s.trimMargin()",
            "trimMargin" to """val r = s.trimMargin(">")""",
            // Already lowered before #234 — here so the table proves it stays that way.
            "padStart" to "val r = s.padStart(5, '0')",
            "padEnd" to "val r = s.padEnd(5, '0')",
            "repeat" to "val r = s.repeat(3)",
            "uppercase" to "val r = s.uppercase()",
            "substring" to "val r = s.substring(1, 3)",
            "startsWith" to """val r = s.startsWith("a")""",
            "contains" to """val r = s.contains("a")""",
            "isEmpty" to "val r = s.isEmpty()",
            "toInt" to "val r = s.toInt()",
        )

    @Test
    fun `no string member is emitted verbatim onto a JS string`() {
        val verbatim = mutableListOf<String>()
        var lowered = 0
        for ((member, body) in calls) {
            try {
                val js = transpile(body)
                // The receiver is the parameter `s` — a bare JS string at runtime.
                if (Regex("""\bs\.$member\(""").containsMatchIn(js) && member !in stringPrototype) {
                    verbatim += "$member -> ${Regex("""[^\n]*\bs\.$member\([^\n]*""").find(js)?.value?.trim()}"
                } else {
                    lowered++
                }
            } catch (e: KtoxUnsupportedException) {
                // A rejection must NAME the member — an un-actionable message is no better than
                // the TypeError it replaces.
                assertTrue(member in e.message.orEmpty(), "the rejection of '$member' must name it: ${e.message}")
            }
        }
        assertTrue(
            verbatim.isEmpty(),
            "these reached a JS string verbatim and are a TypeError at first use — lower them or " +
                "reject them by name:\n" + verbatim.joinToString("\n") { "  $it" },
        )
        assertTrue(lowered == calls.size, "expected every table entry to be lowered, got $lowered/${calls.size}")
    }

    @Test
    fun `the substring family names its receiver exactly once`() {
        // The receiver may be a call with side effects, so a lowering that interpolates it twice
        // runs it twice. Every member of the family probes the delimiter's index AND slices around
        // it, so single evaluation has to be structural — an IIFE parameter, as `removeAll` does.
        for (member in listOf("substringBefore", "substringBeforeLast", "substringAfter", "substringAfterLast")) {
            val js = transpile("""val r = t.substringAfter("x").$member("_")""")
            val innerLowerings = Regex("""\.indexOf\(|\.lastIndexOf\(""").findAll(js).count()
            assertTrue(
                innerLowerings == 2,
                "`$member` on a lowered receiver must probe once per step (got $innerLowerings):\n$js",
            )
        }
    }
}
