package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The RUNTIME contract of the string helpers in ktox-lib.lua, EXECUTED under LuaJ (the idiom of
 * [LuaStableSortTest]). Every expected value is produced by calling the REAL Kotlin stdlib in the
 * test JVM, so these are Kotlin-parity assertions by construction.
 *
 * The `substringBefore`/`substringAfter` family had no helper at all (pocket2 KTOX-ISSUES #234 in
 * the JS emitter, the same hole here), and the missing-delimiter case — no occurrence answers the
 * WHOLE receiver, not "" — is exactly what these functions exist for, so a helper that returned ""
 * would load clean and be silently wrong.
 */
class LuaStringHelperRuntimeTest {
    private fun eval(expr: String): String {
        val globals = JsePlatform.standardGlobals()
        // A helper that loops forever fails its case instead of hanging the suite.
        globals.load(LuaTimeLimit())
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        return globals.load("return tostring($expr)", "string-helper-check.lua").call().tojstring()
    }

    /** How Kotlin's answer reads once lua has `tostring`ed it. */
    private fun expected(v: Any?): String =
        when (v) {
            null -> "nil"
            is Boolean -> v.toString()
            is Int -> v.toString()
            is Double -> if (v == Math.floor(v) && !v.isInfinite()) v.toInt().toString() else v.toString()
            else -> v.toString()
        }

    private fun check(cases: List<Triple<String, String, Any?>>) {
        for ((label, expr, kotlinAnswer) in cases) {
            assertEquals(expected(kotlinAnswer), eval(expr), "$label: `$expr` must answer what Kotlin answers")
        }
    }

    private val s = "npc_dota_hero_antimage_mega"
    private val q = "\"$s\""

    @Test
    fun `substringBefore and substringBeforeLast honour the missing-delimiter contract`() {
        check(
            listOf(
                Triple("first hit", """ktox_substringBefore($q, "_")""", s.substringBefore("_")),
                // THE contract: no occurrence ⇒ the whole receiver, not "".
                Triple("missing", """ktox_substringBefore($q, "zzz")""", s.substringBefore("zzz")),
                Triple(
                    "missing, explicit",
                    """ktox_substringBefore($q, "zzz", "none")""",
                    s.substringBefore("zzz", "none"),
                ),
                Triple("hit at 0", """ktox_substringBefore($q, "npc", "none")""", s.substringBefore("npc", "none")),
                Triple("empty delimiter", """ktox_substringBefore($q, "")""", s.substringBefore("")),
                Triple("empty receiver", """ktox_substringBefore("", "_")""", "".substringBefore("_")),
                Triple("last hit", """ktox_substringBeforeLast($q, "_")""", s.substringBeforeLast("_")),
                Triple(
                    "last, multichar",
                    """ktox_substringBeforeLast($q, "_hero_")""",
                    s.substringBeforeLast("_hero_"),
                ),
                Triple("last, missing", """ktox_substringBeforeLast($q, "zzz")""", s.substringBeforeLast("zzz")),
                Triple(
                    "last, missing explicit",
                    """ktox_substringBeforeLast($q, "zzz", "none")""",
                    s.substringBeforeLast("zzz", "none"),
                ),
                // Kotlin's lastIndexOf searches back from lastIndex: an empty delimiter last occurs at length - 1, and
                // not at all in an empty receiver.
                Triple("last, empty delimiter", """ktox_substringBeforeLast($q, "")""", s.substringBeforeLast("")),
                Triple(
                    "last, empty delimiter and receiver",
                    """ktox_substringBeforeLast("", "", "none")""",
                    "".substringBeforeLast("", "none"),
                ),
                // A lua pattern metacharacter is a PLAIN delimiter in Kotlin.
                Triple("pattern char", """ktox_substringBefore("a.b.c", ".")""", "a.b.c".substringBefore(".")),
            ),
        )
    }

    @Test
    fun `substringAfter and substringAfterLast skip the delimiter by its own length`() {
        check(
            listOf(
                Triple("first hit", """ktox_substringAfter($q, "_")""", s.substringAfter("_")),
                Triple("multichar", """ktox_substringAfter($q, "dota_")""", s.substringAfter("dota_")),
                Triple("trailing", """ktox_substringAfter($q, "_mega")""", s.substringAfter("_mega")),
                Triple("missing", """ktox_substringAfter($q, "zzz")""", s.substringAfter("zzz")),
                Triple(
                    "missing, explicit",
                    """ktox_substringAfter($q, "zzz", "none")""",
                    s.substringAfter("zzz", "none"),
                ),
                Triple("empty delimiter", """ktox_substringAfter($q, "")""", s.substringAfter("")),
                Triple("last hit", """ktox_substringAfterLast($q, "_")""", s.substringAfterLast("_")),
                Triple("last, multichar", """ktox_substringAfterLast($q, "_hero_")""", s.substringAfterLast("_hero_")),
                Triple("last, missing", """ktox_substringAfterLast($q, "zzz")""", s.substringAfterLast("zzz")),
                Triple(
                    "last, missing explicit",
                    """ktox_substringAfterLast($q, "zzz", "none")""",
                    s.substringAfterLast("zzz", "none"),
                ),
                // Kotlin's lastIndexOf searches back from lastIndex: an empty delimiter last occurs at length - 1, and
                // not at all in an empty receiver.
                Triple("last, empty delimiter", """ktox_substringAfterLast($q, "")""", s.substringAfterLast("")),
                Triple(
                    "last, empty delimiter and receiver",
                    """ktox_substringAfterLast("", "", "none")""",
                    "".substringAfterLast("", "none"),
                ),
                Triple("pattern char", """ktox_substringAfterLast("a.b.c", ".")""", "a.b.c".substringAfterLast(".")),
            ),
        )
    }

    @Test
    fun `removePrefix, removeSuffix and removeSurrounding return the receiver when they do not match`() {
        check(
            listOf(
                Triple("prefix hit", """ktox_removePrefix($q, "npc_")""", s.removePrefix("npc_")),
                Triple("prefix miss", """ktox_removePrefix($q, "zzz")""", s.removePrefix("zzz")),
                Triple("suffix hit", """ktox_removeSuffix($q, "_mega")""", s.removeSuffix("_mega")),
                Triple("suffix miss", """ktox_removeSuffix($q, "zzz")""", s.removeSuffix("zzz")),
                Triple("surrounding", """ktox_removeSurrounding("'quoted'", "'")""", "'quoted'".removeSurrounding("'")),
                Triple("one end only", """ktox_removeSurrounding("'half", "'")""", "'half".removeSurrounding("'")),
                Triple("other end only", """ktox_removeSurrounding("half'", "'")""", "half'".removeSurrounding("'")),
                // The length rule: one "'" cannot be both ends of itself.
                Triple("too short", """ktox_removeSurrounding("'", "'")""", "'".removeSurrounding("'")),
                Triple("exactly the affixes", """ktox_removeSurrounding("''", "'")""", "''".removeSurrounding("'")),
                Triple("two affixes", """ktox_removeSurrounding("[x]", "[", "]")""", "[x]".removeSurrounding("[", "]")),
                Triple(
                    "two affixes, miss",
                    """ktox_removeSurrounding("[x", "[", "]")""",
                    "[x".removeSurrounding("[", "]"),
                ),
                Triple(
                    "two affixes, empty",
                    """ktox_removeSurrounding("[]", "[", "]")""",
                    "[]".removeSurrounding("[", "]"),
                ),
                Triple("empty receiver", """ktox_removeSurrounding("", "[", "]")""", "".removeSurrounding("[", "]")),
            ),
        )
    }

    @Test
    fun `commonPrefixWith, commonSuffixWith, toBoolean and toCharArray match Kotlin`() {
        check(
            listOf(
                Triple(
                    "common prefix",
                    """ktox_commonPrefixWith("npc_dota_hero_axe", "npc_dota_hero_antimage")""",
                    "npc_dota_hero_axe".commonPrefixWith("npc_dota_hero_antimage"),
                ),
                Triple("no common prefix", """ktox_commonPrefixWith("abc", "xyz")""", "abc".commonPrefixWith("xyz")),
                Triple(
                    "common suffix",
                    """ktox_commonSuffixWith("hero_axe", "npc_axe")""",
                    "hero_axe".commonSuffixWith("npc_axe"),
                ),
                Triple("no common suffix", """ktox_commonSuffixWith("abc", "xyz")""", "abc".commonSuffixWith("xyz")),
                Triple("toBoolean upper", """ktox_toBoolean("TRUE")""", "TRUE".toBoolean()),
                Triple("toBoolean lower", """ktox_toBoolean("true")""", "true".toBoolean()),
                Triple("toBoolean other", """ktox_toBoolean("yes")""", "yes".toBoolean()),
                Triple(
                    "toCharArray",
                    """table.concat(ktox_toCharArray("abc"), "|")""",
                    "abc".toCharArray().joinToString("|"),
                ),
            ),
        )
    }
}
