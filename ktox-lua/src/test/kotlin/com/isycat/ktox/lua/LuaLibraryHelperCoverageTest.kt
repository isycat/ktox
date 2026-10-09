package com.isycat.ktox.lua

import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.lua.transpiler.ktoxLibDefines
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every name core registers for helper routing is either DEFINED in ktox-lib.lua or listed below as a
 * deliberate refusal. Nothing may be registered and merely absent.
 *
 * This is the test that would have caught pocket2 KTOX-ISSUES #235 at build time. Fifteen names had
 * been added to [KotlinMetadata.STRING_FUNCTIONS] with no helper behind them, and registration was
 * doubly harmful: it routed the call to `ktox_<name>` (a nil global) AND — because the emitter's
 * unlowered-member guard asked "is this name registered?" rather than "does the library define it?" —
 * exempted it from the guard that exists to catch exactly that. pocket2's shipped addon tree carries a
 * `ktox_replaceFirstChar(name, …)` call written on the strength of it.
 *
 * A name on the refusal list has to be REFUSED, not merely undefined; the overload-parity suites
 * ([LuaStringOverloadParityTest]) are what hold that end, by executing every spelling and demanding
 * either Kotlin's answer or a loud rejection.
 */
class LuaLibraryHelperCoverageTest {
    /**
     * Names core registers that ktox-lib.lua deliberately does not implement, each because there is no
     * faithful lua answer — not because nobody got round to it.
     */
    private val refused: Map<String, String> =
        mapOf(
            "toRegex" to
                "Kotlin's Regex is Java-flavoured regex; lua patterns are a different language " +
                "(`%` escapes, no alternation, `\\d` matches a literal d)",
            "titlecase" to "titlecase is not uppercase for the digraphs, and lua carries no such table",
            "titlecaseChar" to "titlecase is not uppercase for the digraphs, and lua carries no such table",
            "category" to "a Unicode general category needs a table lua 5.1 does not carry",
            "isDefined" to "a Unicode-definedness answer needs a table lua 5.1 does not carry",
            "isSurrogate" to "surrogates are a UTF-16 concept; a lua string is bytes",
            "isJavaIdentifierPart" to "a JVM-specific classification with no lua meaning",
            "isJavaIdentifierStart" to "a JVM-specific classification with no lua meaning",
            // Char members whose helper is deliberately named for what it does to a one-character
            // string rather than for the Kotlin member (`code` is a PROPERTY on one side and
            // `string.byte` on the other) — the emitter maps these before routing.
            "code" to "routed as ktox_charCode",
            "toChar" to "routed as ktox_charFromCode",
            // The operator, whose helper the emitter selects from the operand's static type; a runtime dispatcher
            // (ktox_minus) answered nothing the typed helpers do not, and is gone.
            "minus" to "routed by the operand's type as ktox_minusElement, ktox_minusAll, ktox_mapMinusKey or ktox_mapMinus",
            // The runtime library's (written in Kotlin): the frontend binds every asSequence there, and nothing routes it
            // to ktox-lib on lua.
            "asSequence" to "the runtime library's",
            // A Sequence's constrainOnce is the runtime library's as well (no Iterable has one); C++ renders it by this
            // registered name, and lua's hand-written copy, which nothing reached, is gone.
            "constrainOnce" to "the runtime library's",
            // Written in Kotlin (ktox-core's Collections.kt) and bound there by the frontend; lua's hand-written copy
            // threw "null element found at index i." where Kotlin names the collection, and is gone.
            "requireNoNulls" to "the Kotlin-written runtime's",
        )

    /**
     * Whether the Kotlin-written runtime (ktox-core's Collections.kt) answers [name] on lua for every receiver: it
     * declares the function, and lua keeps no face of it for ktox-lib. The frontend binds such a call to the runtime's
     * declaration, so no helper is routed to and none need exist - the hand-written `ktox_filterTo` and its kin were
     * dead code behind the registry's name.
     */
    private fun runtimeAnswers(name: String): Boolean =
        name in com.isycat.ktox.core.KtoxKotlinRuntime.names &&
            KotlinToLuaTranspiler.KOTLIN_RUNTIME_FUNCTIONS.kept.none { it == name || it.endsWith(".$name") }

    @Test
    fun `every routed registry name has a ktox-lib helper or a stated refusal`() {
        val routed =
            KotlinMetadata.SCOPE_FUNCTIONS +
                KotlinMetadata.ITERABLE_FUNCTIONS +
                KotlinMetadata.MUTABLE_COLLECTION_FUNCTIONS +
                KotlinMetadata.MAP_FUNCTIONS +
                KotlinMetadata.STRING_FUNCTIONS +
                KotlinMetadata.CHAR_FUNCTIONS +
                KotlinMetadata.CHAR_PROPERTIES
        val missing = routed.filterNot { ktoxLibDefines(it) || it in refused || runtimeAnswers(it) }
        assertTrue(
            missing.isEmpty(),
            "these names are REGISTERED for helper routing and ktox-lib.lua defines no ktox_<name> for " +
                "them, so every call site emits a nil global — add the helper, or add the name to this " +
                "test's `refused` map with the reason there is no faithful lua answer:\n" +
                missing.sorted().joinToString("\n") { "  ktox_$it" },
        )
    }

    @Test
    fun `every helper the emitter names directly is defined`() {
        // These are not registry-routed — the emitter splices them by name (map construction,
        // ordered map iteration, and the shared __newindex appender ktox_mapOf installs), so no
        // registry sweep can catch their absence. A missing one is #235's class: every map
        // literal in the shipped tree calls a nil global.
        val emitted = listOf("mapOf", "mpairs", "mapAppendKey", "pairsToMap", "entries", "iter")
        val missing = emitted.filterNot { ktoxLibDefines(it) }
        assertTrue(
            missing.isEmpty(),
            "the emitter names these helpers directly and ktox-lib.lua does not define them:\n" +
                missing.sorted().joinToString("\n") { "  ktox_$it" },
        )
    }

    @Test
    fun `the refusal list names nothing the library actually defines`() {
        // A refusal that is quietly implemented is a stale comment at best and a contradiction at
        // worst: the emitter would route the call while this file claims it cannot be rendered.
        val contradictions = refused.keys.filter { ktoxLibDefines(it) }
        assertTrue(
            contradictions.isEmpty(),
            "these are listed as refused but ktox-lib.lua defines them — drop them from the list:\n" +
                contradictions.sorted().joinToString("\n") { "  ktox_$it" },
        )
    }
}
