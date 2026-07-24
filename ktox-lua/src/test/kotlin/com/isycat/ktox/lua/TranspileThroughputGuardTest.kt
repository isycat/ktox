package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * PERFORMANCE REGRESSION GUARD: transpiles a synthetic multi-file project and FAILS when
 * throughput drops below budget. Build-time regressions shipped repeatedly with no test
 * noticing (pocket2: a whole-module K1 pre-prime landed on the incremental path and cost
 * every one-file build ~16s); this is the tripwire.
 *
 * The budget is deliberately loose (CI machines vary) — it exists to catch 2-3x
 * regressions, not 10% drift. Ratchet it DOWN as the transpiler gets faster; never up
 * without a written justification.
 */
class TranspileThroughputGuardTest {
    private fun codeFile(i: Int): String =
        """
        package bench.pkg$i

        class Thing$i(val id: Int, val name: String) {
            var hits: Int = 0

            fun poke(amount: Int): Int {
                hits += amount
                return hits
            }

            fun describe(): String = "thing-" + name + ":" + id
        }

        object Registry$i {
            private val items = mutableMapOf<String, Thing$i>()

            fun register(name: String): Thing$i {
                val t = Thing$i(items.size, name)
                items[name] = t
                return t
            }

            fun total(): Int = items.values.sumOf { it.hits }

            fun busiest(): Thing$i? = items.values.maxByOrNull { it.hits }
        }

        fun churn$i(rounds: Int): Int {
            val names = (0 until rounds).map { "n" + it }
            names.forEach { n -> Registry$i.register(n).poke(n.length) }
            return names.filter { it.length > 2 }.map { it.uppercase() }.count { it.startsWith("N") }
        }
        """.trimIndent()

    private fun dataFile(i: Int): String {
        val entries = (0 until 120).joinToString("\n") { "    m[\"key${i}_$it\"] = \"value-$it\"" }
        return """
        @file:com.isycat.ktox.annotations.KtoxDataFile

        package bench.data$i

        val Table$i: Map<String, String> = buildTable$i()

        private fun buildTable$i(): Map<String, String> {
            val m = mutableMapOf<String, String>()
$entries
            return m
        }
        """.trimIndent()
    }

    @Test
    fun `full-batch transpile throughput stays within budget`() {
        // Phase breakdown in this JVM (harmless if KtoxTiming already initialized).
        System.setProperty("ktox.timing", "true")
        val dir = Files.createTempDirectory("ktox-throughput").toFile()
        try {
            val files =
                (0 until 30).map { i -> File(dir, "Code$i.kt").apply { writeText(codeFile(i)) } } +
                    (0 until 10).map { i -> File(dir, "Data$i.kt").apply { writeText(dataFile(i)) } }
            fun mark(label: String, since: Long): Long {
                System.err.println("[throughput] $label: ${(System.nanoTime() - since) / 1_000_000}ms")
                return System.nanoTime()
            }
            var t = System.nanoTime()
            KotlinToLuaTranspiler().use { transpiler ->
                t = mark("env", t)
                val index = transpiler.buildSymbolIndex(files, listOf(dir))
                t = mark("index", t)
                val parsed = files.map { it to transpiler.parseFile(it) }
                t = mark("parse", t)
                // Warm-up is deliberately NOT excluded: users pay environment setup on
                // every task run today, so the guard measures the real thing.
                val started = System.nanoTime()
                val results =
                    transpiler.transpileBatchWithMapping(
                        files = parsed.map { (f, kt) -> kt to f.name },
                        symbolIndex = index,
                        allParsedFiles = parsed.map { it.second },
                    )
                val elapsedMs = (System.nanoTime() - started) / 1_000_000
                mark("batch", started)
                com.isycat.ktox.core.KtoxTiming.dumpCounters("guard")
                assertTrue(results.size == files.size && results.all { it.second.content.isNotBlank() })
                val perFileMs = elapsedMs / files.size
                // Ratcheted 200 → 150 (2026-07): property-keyed type-inference memo + memoized
                // process-classpath index + forName resource probe brought ~310ms/file to ~110.
                val budgetPerFileMs = 150L
                assertTrue(
                    perFileMs <= budgetPerFileMs,
                    "TRANSPILE THROUGHPUT REGRESSION: ${files.size} files took ${elapsedMs}ms " +
                        "(${perFileMs}ms/file; budget ${budgetPerFileMs}ms/file). " +
                        "Find the regression — do not raise the budget without a written why.",
                )
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
