package com.isycat.ktox.js

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Syntax-checks emitted `.js` with the system `node --check` — parse only, nothing executes.
 * Shared by the `checkJsOutput` Gradle task (whole output dir on `check`) and dev watchers (the
 * single re-transpiled file per save), so both paths give the same verdict. ktox bundles no JS
 * engine, so everything is best-effort: without `node` on PATH the check reports unavailable.
 */
object JsOutputChecker {
    /** Probed once per JVM — the PATH does not change mid-build. */
    val nodeAvailable: Boolean by lazy {
        runCatching {
            val probe = ProcessBuilder("node", "--version").redirectErrorStream(true).start()
            probe.inputStream.bufferedReader().readText()
            probe.waitFor(10, TimeUnit.SECONDS) && probe.exitValue() == 0
        }.getOrDefault(false)
    }

    /** The first error line for [file], or null when it parses clean (or node is unavailable). */
    fun checkFile(file: File): String? {
        if (!nodeAvailable) return null
        val proc =
            ProcessBuilder("node", "--check", file.absolutePath)
                .redirectErrorStream(true)
                .start()
        val output = proc.inputStream.bufferedReader().readText()
        if (!proc.waitFor(30, TimeUnit.SECONDS)) {
            proc.destroyForcibly()
            return "node --check timed out"
        }
        if (proc.exitValue() == 0) return null
        return output
            .lineSequence()
            .firstOrNull { it.contains("Error") }
            ?: output.lineSequence().firstOrNull().orEmpty()
    }
}
