package com.isycat.ktox.js

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every `ktox_*` helper the JS emitters can render is DEFINED in a shipped runtime.
 *
 * The emit-without-definition class of bug: the transpiler lowers a construct to a helper call, no
 * resource defines the helper, and the first use is a ReferenceError in a VM (pocket2's whole
 * inventory went down on an undefined `ktox_rangeTo` from `count in 6..7`).
 *
 * The list of names is SCANNED out of the emitters rather than written down here. A hand-kept list
 * is the drift this test exists to catch — it would go stale on the first helper someone adds, and
 * go stale silently.
 */
class JsRuntimeCompletenessTest {
    private val emitterSources: List<File> =
        listOf(File("src/main"), File("../ktox-panorama/src/main"))
            .filter { it.exists() }
            .flatMap { it.walkTopDown().filter { file -> file.isFile && file.extension == "kt" }.toList() }

    /** A helper NAME rendered inside a string literal — `"ktox_rangeTo($from, $to)"`. */
    private val emittedCall = Regex("""\"[^\"\n]*?\b(ktox_[A-Za-z_][A-Za-z0-9_]*)\(""")

    private val defined: Set<String> by lazy {
        val libs =
            listOf(KtoxJsRuntime.lib, KtoxJsRuntime.panorama, sequenceLib())
                .joinToString("\n")
        // A runtime TYPE (`class ktox_Pair`) is a definition as a helper function is: the emitter renders `new ktox_Pair(`.
        Regex("""(?:function|class)\s+(ktox_[A-Za-z0-9_]*)\s*[(\s{]""").findAll(libs).map { it.groupValues[1] }.toSet()
    }

    private fun sequenceLib(): String =
        KtoxJsRuntime::class.java.classLoader
            .getResourceAsStream("ktox_sequence.js")
            ?.readBytes()
            ?.decodeToString()
            ?: File("src/main/resources/ktox_sequence.js").readText()

    @Test
    fun `every helper the emitters render has a definition`() {
        assertTrue(emitterSources.isNotEmpty(), "no emitter sources found to scan")
        val emitted =
            emitterSources
                .flatMap { file ->
                    file.readLines().filterNot { line ->
                        // A helper NAMED in prose is not a helper emitted.
                        line.trimStart().startsWith("//") || line.trimStart().startsWith("*")
                    }
                }.flatMap { line -> emittedCall.findAll(line).map { it.groupValues[1] } }
                .toSet()
        assertEquals(
            emptySet(),
            emitted - defined,
            "emitted by a JS emitter and defined in no shipped runtime — a ReferenceError at first use",
        )
    }

    @Test
    fun `the runtime publishes every helper it declares as a global`() {
        // The emitted call site is a BARE name in every module system, and a top-level `function` or
        // `class` is module-scoped under ESM and CommonJS. A helper declared but not published is
        // defined and still unreachable — the same ReferenceError, one step further in.
        val declared =
            Regex("""^(?:function|class)\s+(ktox_[A-Za-z0-9_]*)\b""", RegexOption.MULTILINE)
                .findAll(KtoxJsRuntime.lib)
                .map { it.groupValues[1] }
                .toSet()
        assertTrue(declared.isNotEmpty(), "ktox_lib.js declares no helpers — the scan is broken")
        val unpublished = declared.filterNot { KtoxJsRuntime.lib.contains("globalThis.$it = $it;") }
        assertEquals(emptyList(), unpublished, "declared in ktox_lib.js but never published on globalThis")
    }

    @Test
    fun `the runtime publishes after its last declaration`() {
        // A class is in its temporal dead zone until its declaration runs, where a function is hoisted: a
        // publishing block that precedes a class throws at load, and every module that imports the runtime
        // with it.
        val publish = KtoxJsRuntime.lib.indexOf("if (typeof globalThis !== \"undefined\") {")
        assertTrue(publish >= 0, "ktox_lib.js has no publishing block")
        val lastDeclaration =
            Regex("""^(?:function|class|const|let|var)\s+ktox_""", RegexOption.MULTILINE)
                .findAll(KtoxJsRuntime.lib)
                .last()
                .range
                .first
        assertTrue(publish > lastDeclaration, "the publishing block precedes a declaration of ktox_lib.js")
    }
}
