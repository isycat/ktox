package com.isycat.ktox.lua

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ARCHITECTURE GUARD (the one-name rule): language modules RENDER a lowered tree; core RESOLVES.
 * No lua emission code may call name-resolution APIs — the lowering pass has already rewritten or
 * stamped every final name. Blessed exception: `producesString`'s bare-name String-ness probe
 * (a pure TYPE fact for the `..`-vs-`+` concat decision; no name can flow out of it).
 */
class ArchitectureNoResolutionTest {
    private val forbidden =
        listOf(
            "resolveCallNativeName",
            "resolveSymbolForReceiver",
            "resolveMemberPropertyAccess",
            "resolveNativeNameFromClasspath",
            "resolveTopLevelPropertyNativeNameByShortName",
            "resolveInheritedNativeName",
            ".nativeName(",
        )

    @Test
    fun `lua emission code never calls name-resolution APIs`() {
        val srcRoot = File("src/main/kotlin")
        assertTrue(srcRoot.isDirectory, "test must run from the module dir (cwd=${File(".").absolutePath})")
        val violations = mutableListOf<String>()
        srcRoot.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            file.readLines().forEachIndexed { i, line ->
                val code = line.substringBefore("//")
                val trimmed = code.trimStart()
                // Skip KDoc/comment lines and imports — the guard targets CALLS.
                if (trimmed.startsWith("*") || trimmed.startsWith("/*") || trimmed.startsWith("import")) {
                    return@forEachIndexed
                }
                forbidden.forEach { name ->
                    if (code.contains(name)) {
                        violations += "${file.name}:${i + 1}: $name"
                    }
                }
            }
        }
        assertTrue(
            violations.isEmpty(),
            "language modules render, core resolves — remove these resolution calls:\n" +
                violations.joinToString("\n"),
        )
    }
    /**
     * ARCHITECTURE GUARD (consumer neutrality): the ktox suite is generic language/platform
     * tooling — no GAME-specific concept may appear in its sources (platform targets like
     * Panorama/V8 are fine; a game's annotations or APIs are not). Game-specific behavior
     * arrives through configuration (extensions, env configs, exclusion lists).
     */
    @Test
    fun `sources contain no game-specific concepts`() {
        val forbiddenTerms = listOf("dota", "Dota", "DOTA", "KvSource")
        val srcRoot = File("src/main/kotlin")
        assertTrue(srcRoot.isDirectory, "test must run from the module dir")
        val hits = mutableListOf<String>()
        srcRoot.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            file.readLines().forEachIndexed { i, line ->
                forbiddenTerms.forEach { term ->
                    if (line.contains(term)) {
                        hits += "${file.name}:${i + 1}: $term"
                    }
                }
            }
        }
        assertTrue(
            hits.isEmpty(),
            "the ktox suite is game-neutral — remove these:" + "\n" + hits.joinToString("\n"),
        )
    }
}
