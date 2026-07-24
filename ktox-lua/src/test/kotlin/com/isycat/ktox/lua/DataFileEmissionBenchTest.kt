package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Focused benchmark for the DATA-FILE tail (task #45): pocket2's emission wall clock IS
 * one generated `@KtoxDataFile` config file (~2s for AbilityConfigData.kt). This
 * reproduces that shape at scale so `-Dktox.jfr=<path>` profiling attributes the cost.
 *
 * Not a budget guard (TranspileThroughputGuardTest owns budgets) — it prints phase times
 * and asserts only that output was produced.
 */
class DataFileEmissionBenchTest {
    @Test
    fun `big data file transpiles and reports timing`() {
        System.setProperty("ktox.timing", "true")
        val dir = Files.createTempDirectory("ktox-datafile-bench").toFile()
        try {
            val support = File(dir, "Support.kt")
            support.writeText(
                """
                package bench.data

                data class LearnEntry(
                    val level: Int? = null,
                    val machine: Boolean = false,
                )
                """.trimIndent(),
            )
            // pocket2's REAL data-file tail shape (LearnSetConfig): few statements, each a
            // giant single expression of ~50 nested NAMED-ARG ctor calls inside one mapOf.
            val entries =
                (0 until 400).joinToString("\n") { i ->
                    val pairs =
                        (0 until 50).joinToString(", ") { j ->
                            if (j % 2 == 0) {
                                "\"move$j\" to LearnEntry(machine = true)"
                            } else {
                                "\"move$j\" to LearnEntry(level = ${j + i % 40})"
                            }
                        }
                    "    m[\"unit_$i\"] = mapOf($pairs)"
                }
            val data = File(dir, "BigData.kt")
            data.writeText(
                """
                @file:com.isycat.ktox.annotations.KtoxDataFile

                package bench.data

                val BigTable: Map<String, Map<String, LearnEntry>> = buildBigTable()

                private fun buildBigTable(): Map<String, Map<String, LearnEntry>> {
                    val m = mutableMapOf<String, Map<String, LearnEntry>>()
                $entries
                    return m
                }
                """.trimIndent(),
            )
            val files = listOf(support, data)
            KotlinToLuaTranspiler().use { transpiler ->
                val index = transpiler.buildSymbolIndex(files, listOf(dir))
                val parsed = files.map { it to transpiler.parseFile(it) }
                val started = System.nanoTime()
                val results =
                    transpiler.transpileBatchWithMapping(
                        files = parsed.map { (f, kt) -> kt to f.name },
                        symbolIndex = index,
                        allParsedFiles = parsed.map { it.second },
                        // Force the two-phase path (2 files would otherwise run small-batch).
                        parallelism = 2,
                    )
                System.err.println(
                    "[datafile-bench] total: ${(System.nanoTime() - started) / 1_000_000}ms " +
                        "(400x50 named-arg entries)",
                )
                com.isycat.ktox.core.KtoxTiming.dumpCounters("datafile-bench")
                assertTrue(results.all { it.second.content.isNotBlank() })
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
