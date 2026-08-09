package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * THE String member-surface guarantee for lua, the sibling of [CollectionMemberSurfaceTest]: a
 * Kotlin String member is either routed to a `ktox_*` lib helper or rejected — never emitted as a
 * verbatim `s:member(...)` colon call, which lua resolves through the string metatable and answers
 * `attempt to call a nil value (method 'substringBefore')` the first time it runs.
 *
 * The lua emitter routes every name in [com.isycat.ktox.core.KotlinMetadata.STRING_FUNCTIONS] to
 * `ktox_<name>` automatically, so a member missing from that set is not "unlowered" in some visible
 * way — it silently becomes a method call on a lua string. `substringBefore` and its family were in
 * exactly that state, the same root cause as the JS side of pocket2 KTOX-ISSUES #234.
 */
class LuaStringMemberSurfaceTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-string-surface").toFile()

    /**
     * The methods lua's string metatable really carries — the only names a string receiver may be
     * handed as a colon call.
     */
    private val stringMetatable =
        setOf(
            "byte", "char", "dump", "find", "format", "gmatch", "gsub", "len", "lower", "match",
            "rep", "reverse", "sub", "upper",
        )

    private fun transpile(body: String): String {
        val transpiler = KotlinToLuaTranspiler()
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

    private val calls: List<Pair<String, String>> =
        listOf(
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
            "commonPrefixWith" to "val r = s.commonPrefixWith(t)",
            "commonSuffixWith" to "val r = s.commonSuffixWith(t)",
            "toBoolean" to "val r = s.toBoolean()",
            "toCharArray" to "val r = s.toCharArray()",
            // Already routed before this — here so the table proves they stay routed.
            "isBlank" to "val r = s.isBlank()",
            "lines" to "val r = s.lines()",
            "replaceFirst" to """val r = s.replaceFirst("a", "b")""",
            "trimMargin" to "val r = s.trimMargin()",
            "toIntOrNull" to "val r = s.toIntOrNull()",
            "padStart" to "val r = s.padStart(5, '0')",
        )

    @Test
    fun `no string member is emitted as a verbatim lua method call`() {
        val verbatim = mutableListOf<String>()
        for ((member, body) in calls) {
            val lua = transpile(body)
            if (Regex("""\bs:$member\(""").containsMatchIn(lua) && member !in stringMetatable) {
                verbatim += "$member -> ${Regex("""[^\n]*\bs:$member\([^\n]*""").find(lua)?.value?.trim()}"
            }
        }
        assertTrue(
            verbatim.isEmpty(),
            "these reached a lua string as a colon call and are `attempt to call a nil value` at " +
                "first use — add them to STRING_FUNCTIONS with a ktox_ helper:\n" +
                verbatim.joinToString("\n") { "  $it" },
        )
    }

    @Test
    fun `the substring family routes to its lib helper with the arguments in order`() {
        val expectations =
            mapOf(
                """val r = s.substringBefore("_")""" to """ktox_substringBefore(s, "_")""",
                """val r = s.substringBefore("_", "none")""" to """ktox_substringBefore(s, "_", "none")""",
                """val r = s.substringBeforeLast("_")""" to """ktox_substringBeforeLast(s, "_")""",
                """val r = s.substringAfter("_")""" to """ktox_substringAfter(s, "_")""",
                """val r = s.substringAfterLast("_")""" to """ktox_substringAfterLast(s, "_")""",
                """val r = s.removeSurrounding("[", "]")""" to """ktox_removeSurrounding(s, "[", "]")""",
                """val r = s.commonPrefixWith(t)""" to "ktox_commonPrefixWith(s, t)",
                """val r = s.commonSuffixWith(t)""" to "ktox_commonSuffixWith(s, t)",
                """val r = s.toBoolean()""" to "ktox_toBoolean(s)",
                """val r = s.toCharArray()""" to "ktox_toCharArray(s)",
            )
        for ((source, expected) in expectations) {
            val lua = transpile(source)
            assertTrue(expected in lua, "`$source` must emit `$expected`, got:\n$lua")
        }
    }
}
