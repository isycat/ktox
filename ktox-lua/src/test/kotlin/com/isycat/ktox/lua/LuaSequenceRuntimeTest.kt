package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The RUNTIME contract of the SEQUENCE lowerings END TO END — the Kotlin source is TRANSPILED and the
 * emitted lua then EXECUTED under LuaJ with ktox-lib.lua and ktox_sequence.lua loaded, with every
 * expected value produced by calling the REAL Kotlin stdlib in this test JVM.
 *
 * lua's sequence RUNTIME is the better of the two ktox has — lazy, stable, faithful on empty receivers.
 * Every defect pinned here was in the EMITTER's classification of the receiver, and all of them ran
 * clean or died a frame deep inside a helper: `for (x in xs.asSequence())` emitted `ipairs` over a
 * wrapper table whose array part is EMPTY (zero iterations, no error, no output), a member after a
 * TERMINAL kept colon-method style against a plain table (`attempt to call a nil value (method 'map')`),
 * and a destructured lambda over a sequence was map-routed to `:mapTransform(…)`, which no runtime has.
 */
class LuaSequenceRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-seq-runtime").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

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
        for (resource in listOf("/ktox-lib.lua", "/ktox_sequence.lua")) {
            val text = checkNotNull(javaClass.getResource(resource)) { "$resource not on classpath" }.readText()
            globals.load(text, resource).call()
        }
        // Neither `require("ktox-lib")` nor `ktox_require("ktox_sequence")` can resolve in this
        // harness — both libraries are already loaded above.
        val body =
            lua
                .lineSequence()
                .filterNot { it.startsWith("require(") || it.startsWith("ktox_require(") }
                .joinToString("\n")
        globals.load(body, "Test.lua").call()
        for ((i, case) in cases.withIndex()) {
            val (expr, kotlinAnswer) = case
            val raw =
                runCatching { globals.load("return tostring(case$i())", "case.lua").call().tojstring() }
                    .getOrElse { "!! ${it.message}" }
            val actual = if (raw.lowercase().removePrefix("-") == "nan") "NaN" else raw
            assertEquals(expected(kotlinAnswer), actual, "`$expr` must answer what Kotlin answers\n\n$lua")
        }
    }

    @Test
    fun `a for-loop over a sequence drives its generator, not ipairs`() {
        assertKotlinParity(
            prelude =
                """
                fun sumOfChain(xs: List<Int>): Int {
                    var n = 0
                    for (x in xs.asSequence()) n += x
                    return n
                }

                fun sumOfConstructed(): Int {
                    var n = 0
                    for (x in sequenceOf(1, 2, 3).filter { it > 1 }) n += x
                    return n
                }

                fun sumOfParam(s: Sequence<Int>): Int {
                    var n = 0
                    for (x in s) n += x
                    return n
                }
                """.trimIndent(),
            cases =
                listOf(
                    // `ipairs(ktox_asSequence(xs))` walks the wrapper's EMPTY array part: zero
                    // iterations, no error, and the loop body never ran.
                    "sumOfChain(listOf(1, 2, 3))" to 6,
                    "sumOfConstructed()" to sequenceOf(1, 2, 3).filter { it > 1 }.sum(),
                    "sumOfParam(sequenceOf(4, 5))" to 9,
                ),
        )
    }

    @Test
    fun `a member after a sequence terminal takes the plain-table path`() {
        assertKotlinParity(
            listOf(
                // The chain classifier walked through ANY iterable name, so the TERMINAL's result was
                // still classified as a sequence and the next op kept colon-method style against the
                // plain table it produced: `attempt to call a nil value (method 'map')`.
                "sequenceOf(1, 2, 3).toList().map { it * 2 }.joinToString(\",\")" to
                    sequenceOf(1, 2, 3).toList().map { it * 2 }.joinToString(","),
                "sequenceOf(1, 2, 3).toList().joinToString(\",\")" to
                    sequenceOf(1, 2, 3).toList().joinToString(","),
                "sequenceOf(1, 2, 2).toSet().contains(2)" to sequenceOf(1, 2, 2).toSet().contains(2),
                "sequenceOf(1, 2, 3).groupBy { it % 2 }.mapValues { it.value.size }.size" to
                    sequenceOf(1, 2, 3).groupBy { it % 2 }.mapValues { it.value.size }.size,
                // …and the LAZY chain must still route to the sequence methods.
                "sequenceOf(1, 2, 3).filter { it > 1 }.map { it * 2 }.toList().joinToString(\",\")" to
                    sequenceOf(1, 2, 3).filter { it > 1 }.map { it * 2 }.toList().joinToString(","),
            ),
        )
    }

    @Test
    fun `a destructured lambda over a sequence unpacks the element positionally`() {
        assertKotlinParity(
            listOf(
                // "not positively a LIST" counted a Sequence as a map, so MAP_ENTRY_ROUTING renamed
                // the member and the rename became the COLON METHOD: `:mapTransform(…)`, which no
                // runtime carries.
                "sequenceOf(7, 8).withIndex().map { (i, v) -> i + v }.toList().joinToString(\",\")" to
                    sequenceOf(7, 8).withIndex().map { (i, v) -> i + v }.toList().joinToString(","),
                "sequenceOf(1, 2).zip(sequenceOf(3, 4)).map { (a, b) -> a + b }.toList().joinToString(\",\")" to
                    sequenceOf(1, 2).zip(sequenceOf(3, 4)).map { (a, b) -> a + b }.toList().joinToString(","),
                // IndexedValue carries BOTH faces, so the property read resolves against the same
                // record the destructuring does.
                "sequenceOf(7, 8).withIndex().map { it.index }.toList().joinToString(\",\")" to
                    sequenceOf(7, 8).withIndex().map { it.index }.toList().joinToString(","),
                "listOf(7, 8).withIndex().map { it.index }.joinToString(\",\")" to
                    listOf(7, 8).withIndex().map { it.index }.joinToString(","),
                "listOf(7, 8).withIndex().map { (i, v) -> i + v }.joinToString(\",\")" to
                    listOf(7, 8).withIndex().map { (i, v) -> i + v }.joinToString(","),
            ),
        )
    }

    @Test
    fun `sequence plus, toMap, joinToString and the window transforms are lowered`() {
        assertKotlinParity(
            listOf(
                // A raw `+` on two tables: "attempt to perform arithmetic __add on table and table".
                "(sequenceOf(1, 2) + sequenceOf(3)).toList().joinToString(\",\")" to
                    (sequenceOf(1, 2) + sequenceOf(3)).toList().joinToString(","),
                // `toMap` is in MAP_FUNCTIONS only, which neither reject-guard consulted — and NEITHER
                // sequence runtime carried it.
                "sequenceOf(1 to 2, 3 to 4).toMap().size" to sequenceOf(1 to 2, 3 to 4).toMap().size,
                "sequenceOf(1 to 2).toMap().getValue(1)" to sequenceOf(1 to 2).toMap().getValue(1),
                // The postfix landed in the transform slot: "attempt to call a string".
                "sequenceOf(1, 2).joinToString(prefix = \"[\", postfix = \"]\")" to
                    sequenceOf(1, 2).joinToString(prefix = "[", postfix = "]"),
                "sequenceOf(1, 2, 3).joinToString(\", \", limit = 2)" to
                    sequenceOf(1, 2, 3).joinToString(", ", limit = 2),
                "sequenceOf(1, 2).joinToString(\"|\") { \"v\" + it }" to
                    sequenceOf(1, 2).joinToString("|") { "v" + it },
                // The transform was ignored (chunked) and landed in `step` (windowed).
                "sequenceOf(1, 2, 3).chunked(2) { it.size }.toList().joinToString(\",\")" to
                    sequenceOf(1, 2, 3).chunked(2) { it.size }.toList().joinToString(","),
                "sequenceOf(1, 2, 3).windowed(2) { it.size }.toList().joinToString(\",\")" to
                    sequenceOf(1, 2, 3).windowed(2) { it.size }.toList().joinToString(","),
                // `partialWindows = true` landed in `step`: arithmetic on a boolean.
                "sequenceOf(1, 2, 3).windowed(size = 2, partialWindows = true).count()" to
                    sequenceOf(1, 2, 3).windowed(size = 2, partialWindows = true).count(),
            ),
        )
    }

    @Test
    fun `filterIsInstance honours its reified type argument`() {
        assertKotlinParity(
            listOf(
                // The emitter DROPPED the type argument and the helper's `cls == nil` branch answered
                // EVERY element — so `.size` was 2 where Kotlin answers 1, and the caller then treated
                // an Int as a String.
                "listOf<Any>(1, \"a\").filterIsInstance<String>().size" to
                    listOf<Any>(1, "a").filterIsInstance<String>().size,
                "listOf<Any>(1, \"a\").filterIsInstance<String>().joinToString(\",\")" to
                    listOf<Any>(1, "a").filterIsInstance<String>().joinToString(","),
                "listOf<Any>(1, \"a\", 2).filterIsInstance<Int>().size" to
                    listOf<Any>(1, "a", 2).filterIsInstance<Int>().size,
                "sequenceOf<Any>(1, \"a\").filterIsInstance<String>().count()" to
                    sequenceOf<Any>(1, "a").filterIsInstance<String>().count(),
            ),
        )
    }

    @Test
    fun `filterIsInstance answers the SUBTYPE question for a class, a supertype and an interface`() {
        // A PRIMITIVE T was the only T this ever got right (#237). The type argument reached the
        // helper as a QUOTED STRING, and the runtime's string arm answered a SUBTYPE question with
        // `ktox_class_name_of(v) == cls` — an equality on the instance's OWN registered name. So the
        // exact class matched nothing (class tables register no name at all), a subclass never
        // matched its supertype, and a marker interface never matched its implementor: every case
        // below answered 0 where Kotlin answers 1, silently, in both the eager and the lazy path.
        assertKotlinParity(
            prelude =
                """
                interface Marker
                open class Base
                class Derived : Base()
                class Tagged : Marker
                class Blank
                """.trimIndent(),
            cases =
                listOf(
                    "listOf<Any>(Tagged(), Blank()).filterIsInstance<Marker>().size" to
                        listOf<Any>(Tagged(), Blank()).filterIsInstance<Marker>().size,
                    "listOf<Any>(Tagged(), Blank()).filterIsInstance<Tagged>().size" to
                        listOf<Any>(Tagged(), Blank()).filterIsInstance<Tagged>().size,
                    "listOf<Any>(Derived(), Blank()).filterIsInstance<Base>().size" to
                        listOf<Any>(Derived(), Blank()).filterIsInstance<Base>().size,
                    "sequenceOf<Any>(Tagged(), Blank()).filterIsInstance<Marker>().count()" to
                        sequenceOf<Any>(Tagged(), Blank()).filterIsInstance<Marker>().count(),
                    "listOf<Any>(Tagged(), Blank()).filterIsInstanceTo(mutableListOf<Marker>()).size" to
                        listOf<Any>(Tagged(), Blank()).filterIsInstanceTo(mutableListOf<Marker>()).size,
                    "sequenceOf<Any>(Tagged(), Blank()).filterIsInstanceTo(mutableListOf<Marker>()).size" to
                        sequenceOf<Any>(Tagged(), Blank()).filterIsInstanceTo(mutableListOf<Marker>()).size,
                ),
        )
    }
}

/*
 * The mirror declarations the prelude above transpiles: every expected value is the REAL Kotlin
 * answer, computed in this JVM against the same shapes.
 */
private interface Marker

private open class Base

private class Derived : Base()

private class Tagged : Marker

private class Blank
