package com.isycat.ktox.js

import com.isycat.ktox.js.engine.V8Engine
import java.io.File

/**
 * Syntax-checks emitted `.js` on V8, the engine Gradle supplies ([V8Engine]) at the version Valve's Panorama runs:
 * parse only, nothing executes. Shared by the `checkJsOutput` Gradle task (the whole output directory on `check`) and
 * dev watchers (the one re-transpiled file per save), so both give the same verdict. A missing engine is an error,
 * never a skipped check.
 */
object JsOutputChecker {
    /** Scripts handed to one runner call: a whole output directory does not fit one Windows command line. */
    private const val BATCH = 40

    /**
     * Each of [files] that does not parse, with the engine's located error (`…/Hud.js:3: SyntaxError: Unexpected
     * token ';'`). [modules] parses them as ES modules (the plain JS target's `import`/`export`), otherwise as scripts
     * (the V8 target's). Empty when everything parses.
     */
    fun check(
        engineDir: File,
        files: List<File>,
        modules: Boolean,
    ): Map<File, String> {
        val failures = linkedMapOf<File, String>()
        if (modules) {
            // A module's run also fetches what it imports, so each is parsed alone and only an error located in it counts.
            for (file in files) {
                val run = V8Engine.run(engineDir, listOf("--parse-only", "--module", file.absolutePath))
                syntaxErrorIn(run.output, file)?.let { failures[file] = it }
            }
            return failures
        }
        for (batch in files.chunked(BATCH)) {
            if (V8Engine.run(engineDir, listOf("--parse-only") + batch.map { it.absolutePath }).ok) continue
            // Parse-only reports no file and no line: each file is parsed alone, and one that fails is run for its
            // located error. A script that does not parse runs nothing.
            for (file in batch) {
                if (V8Engine.run(engineDir, listOf("--parse-only", file.absolutePath)).ok) continue
                val located = V8Engine.run(engineDir, listOf(file.absolutePath))
                failures[file] = located.output.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "does not parse"
            }
        }
        return failures
    }

    /** The error for [file] alone, or null when it parses. */
    fun checkFile(
        engineDir: File,
        file: File,
        modules: Boolean,
    ): String? = check(engineDir, listOf(file), modules)[file]

    /** The runner's `<path>:<line>: SyntaxError: …` line located in [file], if its output has one. */
    private fun syntaxErrorIn(
        output: String,
        file: File,
    ): String? {
        val path = file.absolutePath.replace('\\', '/')
        return output.lineSequence().firstOrNull { it.startsWith("$path:") && "SyntaxError" in it }?.trim()
    }
}
