package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A member call keeps its object qualifier inside a GENERATED WRAPPER.
 *
 * An elvis, an if-expression and a when-expression each lower to an IIFE so their branches can be
 * statements. A sibling member called from inside one of those emitted as a BARE NAME — a lua
 * global that nothing defines — while the identical call one argument to the left emitted as
 * `Object.member(...)`. Nothing warns: the file loads, and the call is nil the moment it runs.
 *
 * `attempt to call global 'pokedexSizeOf' (a nil value)`, from
 * `portraitSize = pokedexSizeOf(mega?.unitId ?: unit.unitName)` — an argument list holding one
 * qualified call and one bare one, on the same object.
 *
 * ## Why this LOOPS
 * The first cut of this test passed four runs in five. A defect that shows up 20% of the time
 * passes CI by luck, so every case runs [ITERATIONS] times against a freshly built transpiler and
 * reports which iterations failed — one bad iteration fails the test.
 */
class ImplicitReceiverInWrapperTest {
    private companion object {
        /** Enough that a 1-in-5 flake has no realistic chance of hiding. */
        const val ITERATIONS = 50
    }

    private val tempDir: File = Files.createTempDirectory("ktox-lua-implicit-receiver-test").toFile()

    /**
     * Transpiles [source] [ITERATIONS] times, each on its own transpiler, and fails with every
     * distinct bad emission [badLines] finds — flakiness means one green run proves nothing.
     */
    private fun eachRun(
        source: String,
        badLines: (String) -> List<String>,
    ) {
        val failures = LinkedHashMap<String, MutableList<Int>>()
        var lastBadLua: String? = null
        repeat(ITERATIONS) { iteration ->
            val transpiler = KotlinToLuaTranspiler()
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
                val bad = badLines(lua)
                if (bad.isNotEmpty()) lastBadLua = lua
                for (entry in bad) failures.getOrPut(entry) { mutableListOf() }.add(iteration)
            } finally {
                transpiler.close()
            }
        }
        assertTrue(
            failures.isEmpty(),
            failures.entries.joinToString(
                prefix = "unqualified emission in ${failures.values.flatten().distinct().size}/$ITERATIONS runs:\n",
                separator = "\n",
            ) { (bad, runs) -> "  $bad — runs ${runs.take(8)}${if (runs.size > 8) "…" else ""}" } +
                "\n\nemission from a failing run:\n$lastBadLua",
        )
    }

    /** Every call site of [member] in [lua] that carries no qualifier. */
    private fun unqualified(
        lua: String,
        member: String,
    ): List<String> =
        Regex("""(^|[^.:\w])$member\(""", RegexOption.MULTILINE)
            .findAll(lua)
            .map { it.value.trim() }
            .toList()

    @Test
    fun `an object's sibling member stays qualified inside a generated wrapper`() {
        eachRun(
            """
            class Holder(val id: String)

            object Sizes {
                // Each of these puts the sibling call inside a wrapper core generates:
                // an elvis, an if-expression, a when, and a safe-call temp chain.
                fun viaElvis(a: String?, b: String): Int = measure(a ?: b)

                fun viaIf(flag: Boolean, a: String, b: String): Int = measure(if (flag) a else b)

                fun viaWhen(n: Int, a: String, b: String): Int =
                    measure(
                        when (n) {
                            0 -> a
                            else -> b
                        },
                    )

                fun viaSafeCall(a: String?): Int? = a?.let { measure(it) }

                // The shape that actually broke: a SAFE CALL inside the elvis, so the
                // lowering builds a temp chain and distributes the call into both branches.
                fun viaSafeElvis(holder: Holder?, fallback: String): Int = measure(holder?.id ?: fallback)

                // The control: same call, no wrapper around its argument.
                fun direct(a: String): Int = measure(a)

                // DEFINED LAST, on purpose: in the file that broke, the member came after
                // every one of its callers.
                fun measure(id: String): Int = id.length
            }
            """,
        ) { lua ->
            buildList {
                if (!lua.contains("function Sizes.measure(")) add("measure is never defined on the object")
                addAll(unqualified(lua, "measure"))
            }
        }
    }
}
