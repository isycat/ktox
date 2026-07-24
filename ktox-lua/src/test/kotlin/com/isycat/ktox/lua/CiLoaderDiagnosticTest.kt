package com.isycat.ktox.lua

import kotlin.test.Test
import kotlin.test.fail

/**
 * TEMPORARY CI diagnostic — DELETE after the jar-face CI failures are solved.
 *
 * The #100/#126 matrix pins fail ON CI ONLY with "resolved to NOTHING": the transpiler's
 * package scans find no `fixture.lib` facade there, while every local environment (Windows
 * NTFS, WSL ext4, 2-cpu constrained, full-suite) passes. This test always fails, carrying
 * the loader-topology ground truth in its message so the CI log shows exactly which loader
 * sees what.
 */
class CiLoaderDiagnosticTest {
    @Test
    fun `zzz ci loader diagnostic`() {
        fun chain(cl: ClassLoader?): String {
            var c = cl
            val parts = mutableListOf<String>()
            while (c != null) {
                parts.add("${c.javaClass.name}@${System.identityHashCode(c)}")
                c = c.parent
            }
            return parts.joinToString(" -> ").ifEmpty { "null" }
        }

        fun sees(
            cl: ClassLoader?,
            resource: String,
        ): String = cl?.getResource(resource)?.toString() ?: "MISS"

        val defining = com.isycat.ktox.core.KotlinParser::class.java.classLoader
        val context = Thread.currentThread().contextClassLoader
        val probe = "fixture/lib/FixtureLibKt.class"
        val probeNpc = "SameNameNPC.class"
        val transpiler = KotlinToLuaTranspiler()
        val effective = transpiler.classpathClassLoader
        val report =
            buildString {
                appendLine("=== CI loader diagnostic ===")
                appendLine("defining(KotlinParser): ${chain(defining)}")
                appendLine("context(test thread):   ${chain(context)}")
                appendLine("effective(parser):      ${chain(effective)}")
                appendLine("defining sees $probe: ${sees(defining, probe)}")
                appendLine("context  sees $probe: ${sees(context, probe)}")
                appendLine("effective sees $probe: ${sees(effective, probe)}")
                appendLine("effective sees $probeNpc: ${sees(effective, probeNpc)}")
                appendLine("getResources(fixture/lib) via effective: " +
                    runCatching { effective.getResources("fixture/lib").toList() }.getOrElse { listOf("THREW $it") })
                appendLine("java.class.path entries: " +
                    (System.getProperty("java.class.path")?.split(java.io.File.pathSeparator)?.size ?: -1))
                appendLine("java.class.path head: " +
                    System.getProperty("java.class.path")?.take(400))
            }
        transpiler.close()
        fail(report)
    }
}
