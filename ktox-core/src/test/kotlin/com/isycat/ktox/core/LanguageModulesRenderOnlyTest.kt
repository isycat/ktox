package com.isycat.ktox.core

import java.io.File
import kotlin.test.Test
import kotlin.test.fail

/**
 * ARCHITECTURE RATCHET: a language module renders what core decided; it does not decide.
 *
 * Every question about what the program MEANS — a value's type, what a name resolves to, whether a call is the
 * standard library's — is asked once, in core, and handed to every language as a stamp on the lowered tree. A
 * language module that asks it again decides it again, and each language then decides it slightly differently: a
 * JS-only answer printed `n.toString()` as a number (867c37be), and three emitters each decided how a collection
 * prints. With N languages that is N copies of every decision.
 *
 * This test counts, per source file of every `ktox-*` language module (a new language included the moment it
 * exists), the calls that ask such a question, and holds them to [BASELINE]. A file may only go DOWN: moving a
 * decision into core lowers its count, and the baseline is lowered with it in the same commit. A file that asks
 * more than its baseline, or a new file that asks at all, fails.
 */
class LanguageModulesRenderOnlyTest {
    /** The semantic questions, each a call a language module makes into core's analysis or classification. */
    private val questions =
        listOf(
            Regex("""\bKtoxAnalysis\."""),
            Regex("""\bKtoxResolution\b"""),
            Regex("""\bresolution\(\)"""),
            Regex("""\bresolvesTo[A-Za-z]*Type\b"""),
            Regex("""\btypeFqnOf\b"""),
            Regex("""\bgetReceiverFqn\b"""),
            Regex("""\bresolve(?:Element|Key|Selector)[A-Za-z]*\b"""),
            Regex("""\bisScopeFunctionCall\b"""),
            Regex("""\bisStdlibEligibleCall\b"""),
            Regex("""\bboundToStandardLibrary\b"""),
        )

    private val repoRoot: File = File("..").absoluteFile.normalize()

    private fun languageModules(): List<File> =
        repoRoot
            .listFiles { f -> f.isDirectory && f.name.startsWith("ktox-") && f.name !in NOT_LANGUAGES }
            .orEmpty()
            .filter { File(it, "src/main/kotlin").isDirectory }
            .sortedBy { it.name }

    private fun count(file: File): Int =
        file.readLines().sumOf { line ->
            val code = line.substringBefore("//")
            val trimmed = code.trimStart()
            if (trimmed.startsWith("*") || trimmed.startsWith("/*") || trimmed.startsWith("import ")) {
                0
            } else {
                questions.sumOf { it.findAll(code).count() }
            }
        }

    private fun actual(): Map<String, Int> =
        languageModules()
            .flatMap { module ->
                val src = File(module, "src/main/kotlin")
                src.walkTopDown().filter { it.isFile && it.extension == "kt" }.map { file ->
                    "${module.name}/${file.relativeTo(src).invariantSeparatorsPath}" to count(file)
                }
            }.filter { it.second > 0 }
            .toMap()

    private fun baseline(): Map<String, Int> =
        checkNotNull(javaClass.getResource(BASELINE)) { "missing $BASELINE" }
            .readText()
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .associate { line ->
                val (path, n) = line.split('\t')
                path to n.toInt()
            }

    @Test
    fun `language modules make no semantic decision beyond the baseline, and the baseline only shrinks`() {
        val actual = actual()
        val baseline = baseline()
        val grew = actual.filter { (path, n) -> n > (baseline[path] ?: 0) }
        val shrank = baseline.filter { (path, n) -> (actual[path] ?: 0) < n }
        if (grew.isEmpty() && shrank.isEmpty()) return
        fail(
            buildString {
                if (grew.isNotEmpty()) {
                    appendLine("Language modules ask core's questions themselves (decide it in core, stamp the tree, render the stamp):")
                    grew.forEach { (path, n) -> appendLine("  $path: $n, baseline ${baseline[path] ?: 0}") }
                }
                if (shrank.isNotEmpty()) {
                    appendLine("Decisions moved into core — lower $BASELINE to match:")
                    shrank.forEach { (path, n) -> appendLine("  $path: ${actual[path] ?: 0}, baseline $n") }
                }
                appendLine("Current counts:")
                actual.toSortedMap().forEach { (path, n) -> appendLine("$path\t$n") }
            },
        )
    }

    private companion object {
        const val BASELINE = "/language-module-semantic-questions.txt"
        val NOT_LANGUAGES = setOf("ktox-core", "ktox-annotations")
    }
}
