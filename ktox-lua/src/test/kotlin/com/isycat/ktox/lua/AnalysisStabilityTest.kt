package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The K1 oracle answers for EVERY declaration, every run — the property every type-driven emission
 * decision rests on.
 *
 * Priming used to fan `analyzeDeclarations` across a worker pool. The binding trace is synchronized,
 * so no write was lost; that is not the property that matters. Two workers RESOLVE the same shared
 * descriptor and both record it, and K1's write-once slices reject the second:
 *
 * ```
 * Rewrite at slice CONSTRUCTOR_RESOLVED_DELEGATION_CALL key: public constructor PocketError(…)
 *   old value: NewResolvedCallImpl@1bfd4b73  new value: NewResolvedCallImpl@7ea1d9c8
 * ```
 *
 * Every throw dropped a whole chunk of declarations to heuristic typing — a DIFFERENT set each
 * build — and a consumer that asks for a type it cannot get quietly takes its other branch:
 * `x.size` instead of `#x`, an extension instead of a member. Different meanings, not rougher ones.
 * Measured on pocket2: 27 poisoned declarations with the pool, 0 without.
 *
 * The shape below is the one that collided — subclasses sharing a supertype constructor, so
 * resolving any of them forces the same delegation call.
 *
 * ## What this test does and does not prove
 * It pins the INVARIANT: one source, one emission, every run, with the type-driven decision going
 * the right way. It does NOT reproduce the race — batch priming runs from `KtoxBatch` (the Gradle
 * path), and this single-file transpiler API never reaches it, so forcing
 * `-Dktox.parallelAnalysis=6` here changes nothing. The race itself was measured against pocket2:
 * 27 `K1 analysis … failed` warnings with the pool, 0 without.
 */
class AnalysisStabilityTest {
    private companion object {
        const val ITERATIONS = 20
    }

    private val tempDir: File = Files.createTempDirectory("ktox-analysis-stability").toFile()

    /** Subclasses sharing one supertype constructor, plus a type-dependent emission to check. */
    private val sources =
        listOf(
            "Errors.kt" to
                """
                open class PocketError(val text: String)

                class PlayerError(text: String, val playerId: Int) : PocketError(text)

                class BattleError(text: String, val round: Int) : PocketError(text)

                class ShopError(text: String, val slot: Int) : PocketError(text)

                class BenchError(text: String, val index: Int) : PocketError(text)

                class DraftError(text: String, val pick: Int) : PocketError(text)
                """,
            "Unit.kt" to
                """
                class PocketUnit(val id: String)

                class Bench {
                    private val slots: MutableList<PocketUnit> = mutableListOf()

                    fun entering(): List<PocketUnit> = slots
                }
                """,
            "Battle.kt" to
                """
                class Battle {
                    var playerUnitIndex: Int = 0

                    fun step(bench: Bench) {
                        val enteringPlayer: List<PocketUnit> = bench.entering()
                        playerUnitIndex += enteringPlayer.size
                    }
                }
                """,
        )

    @Test
    fun `a shared supertype constructor never costs a declaration its types`() {
        val emissions = mutableSetOf<String>()
        repeat(ITERATIONS) {
            val transpiler = KotlinToLuaTranspiler()
            try {
                val files =
                    sources.map { (name, text) ->
                        File(tempDir, name).apply { writeText(text.trimIndent()) }
                    }
                val lua = transpiler.transpile(files.first { it.name == "Battle.kt" }, allSourceFiles = files)
                emissions +=
                    Regex("""playerUnitIndex[^\n]*""")
                        .find(lua.substringAfter("function Battle:step"))
                        ?.value
                        ?.trim()
                        .orEmpty()
            } finally {
                transpiler.close()
            }
        }
        // ONE emission across every run. A set with two entries IS the bug: the same source
        // compiled two different ways depending on which declarations kept their types.
        assertEquals(
            1,
            emissions.size,
            "the same source must emit the same lua every run; got ${emissions.size} variants: $emissions",
        )
        val emitted = emissions.single()
        assertTrue(
            "#(enteringPlayer)" in emitted,
            "a List's size is the length operator — `.size` is a nil field read on a lua table: $emitted",
        )
    }
}
