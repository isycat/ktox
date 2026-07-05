package com.isycat.ktox.cpp

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Syntax-checks emitted `.hpp` with the system C++ compiler (`-fsyntax-only` — parse + semantic
 * analysis, no codegen, no linking). Every emitted header is self-describing (it includes
 * `ktox-lib.hpp` and its cross-file dependencies relative to the output root), so a per-file
 * check with `-I<outputRoot>` is complete.
 *
 * ktox bundles no C++ compiler, so everything is best-effort: without `g++`/`clang++` on PATH the
 * check reports unavailable — mirroring [com.isycat.ktox.js.JsOutputChecker]'s node-optional
 * pattern. This is also the single source of truth for compiler discovery (the compile task uses
 * it too).
 */
object CppOutputChecker {
    /** Probed once per JVM — the PATH does not change mid-build. Null when no compiler exists. */
    val compiler: String? by lazy {
        listOf("g++", "clang++").firstOrNull { candidate ->
            runCatching {
                val probe =
                    ProcessBuilder(candidate, "--version")
                        .redirectErrorStream(true)
                        .start()
                probe.inputStream.bufferedReader().readText()
                probe.waitFor(10, TimeUnit.SECONDS) && probe.exitValue() == 0
            }.getOrDefault(false)
        }
    }

    /**
     * The first error line for [file] (checked against [includeRoot] with [standard]), or null
     * when it parses clean — or when no compiler is available.
     */
    fun checkFile(
        file: File,
        includeRoot: File,
        standard: String,
    ): String? {
        val cxx = compiler ?: return null
        val proc =
            ProcessBuilder(
                cxx,
                "-fsyntax-only",
                "-x",
                "c++",
                "-std=$standard",
                "-I",
                includeRoot.absolutePath,
                file.absolutePath,
            ).redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader().readText()
        if (!proc.waitFor(60, TimeUnit.SECONDS)) {
            proc.destroyForcibly()
            return "$cxx -fsyntax-only timed out"
        }
        if (proc.exitValue() == 0) return null
        return output
            .lineSequence()
            .firstOrNull { it.contains("error") }
            ?: output.lineSequence().firstOrNull().orEmpty()
    }
}
