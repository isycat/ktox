package com.isycat.ktox.cpp

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Syntax-checks emitted `.hpp` with the system C++ compiler (parse + semantic analysis, no
 * codegen, no linking). Every emitted header is self-describing (it includes `ktox-lib.hpp` and
 * its cross-file dependencies relative to the output root), so a per-file check with the output
 * root on the include path is complete.
 *
 * ktox bundles no C++ compiler, so everything is best-effort: with no toolchain at all the check
 * reports unavailable — mirroring [com.isycat.ktox.js.JsOutputChecker]'s node-optional pattern.
 * This is the single source of truth for toolchain discovery, shared by the compile task and the
 * test-side execution harness. Discovery order: `g++`, `clang++`, `cl` on PATH, then — Windows
 * only — vswhere → vcvars64; probing only g++/clang++ made MSVC-only machines silently skip BOTH
 * checkCppOutput and compileCpp, a green build whose C++ gate never ran.
 */
object CppOutputChecker {
    private val isWindows = System.getProperty("os.name").startsWith("Windows")

    /**
     * One resolved compiler. [environment] replaces the process env when non-empty (MSVC's
     * vcvars); the vcvars route resolves it ONCE per JVM (a temp `.bat` calling vcvars64 then
     * `set`) so every invocation skips the multi-second vcvars startup.
     */
    class Toolchain internal constructor(
        val label: String,
        val isMsvc: Boolean,
        private val binary: String,
        private val environment: Map<String, String>,
    ) {
        /** The parse-only check: gcc-style `-fsyntax-only -x c++`, MSVC `/Zs /TP`. */
        fun syntaxCheckCommand(
            file: File,
            includeRoot: File,
            standard: String,
        ): List<String> =
            if (isMsvc) {
                listOf(
                    binary, "/nologo", "/Zs", "/EHsc", "/std:$standard", "/permissive-",
                    "/I", includeRoot.absolutePath, "/TP", file.absolutePath,
                )
            } else {
                listOf(
                    binary, "-fsyntax-only", "-x", "c++", "-std=$standard",
                    "-I", includeRoot.absolutePath, file.absolutePath,
                )
            }

        /**
         * The compile-to-binary command. `/permissive-` keeps MSVC close to the GCC semantics the
         * other arms use; `/Fo` drops the `.obj` beside the binary instead of the working
         * directory. MSVC appends `.exe` to a bare `/Fe:` name itself.
         */
        fun compileCommand(
            mainCpp: File,
            includeRoot: File,
            exe: File,
            standard: String,
        ): List<String> =
            if (isMsvc) {
                listOf(
                    binary, "/nologo", "/EHsc", "/std:$standard", "/permissive-",
                    "/I", includeRoot.absolutePath,
                    mainCpp.absolutePath,
                    "/Fe:${exe.absolutePath}",
                    "/Fo${exe.parentFile.absolutePath}\\",
                )
            } else {
                listOf(
                    binary, "-std=$standard", "-I", includeRoot.absolutePath,
                    mainCpp.absolutePath, "-o", exe.absolutePath,
                )
            }

        /** Runs [command] under this toolchain's environment; answers (exit code, merged output). */
        fun run(
            command: List<String>,
            workingDir: File?,
            timeoutSeconds: Long,
        ): Pair<Int, String> = runProcess(command, environment, workingDir, timeoutSeconds)
    }

    /** Probed once per JVM — the PATH does not change mid-build. Null when no toolchain exists. */
    val toolchain: Toolchain? by lazy {
        listOf("g++", "clang++")
            .firstOrNull { probes(listOf(it, "--version"), emptyMap()) }
            ?.let { return@lazy Toolchain(it, isMsvc = false, binary = it, environment = emptyMap()) }
        if (probes(listOf("cl"), emptyMap())) {
            return@lazy Toolchain("cl (MSVC)", isMsvc = true, binary = "cl", environment = emptyMap())
        }
        if (isWindows) msvcViaVswhere() else null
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
        val tc = toolchain ?: return null
        val (code, output) = tc.run(tc.syntaxCheckCommand(file, includeRoot, standard), null, timeoutSeconds = 60)
        if (code == 0) return null
        // Both dialects say "error" (gcc `error:`, MSVC `error C1234:`); MSVC also echoes the
        // bare file name first, which carries nothing.
        return output
            .lineSequence()
            .firstOrNull { it.contains("error") }
            ?: output.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
    }

    private fun msvcViaVswhere(): Toolchain? {
        val programFilesX86 = System.getenv("ProgramFiles(x86)") ?: return null
        val vswhere = File(programFilesX86, "Microsoft Visual Studio/Installer/vswhere.exe")
        if (!vswhere.isFile) return null
        val (code, out) =
            runProcess(
                listOf(
                    vswhere.absolutePath, "-latest", "-products", "*",
                    "-requires", "Microsoft.VisualStudio.Component.VC.Tools.x86.x64",
                    "-property", "installationPath",
                ),
                emptyMap(),
                null,
                timeoutSeconds = 60,
            )
        if (code != 0) return null
        val install = out.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        val vcvars = File(install, "VC/Auxiliary/Build/vcvars64.bat")
        if (!vcvars.isFile) return null
        val environment = captureVcvarsEnvironment(vcvars) ?: return null
        // The absolute path matters twice over: Windows resolves a bare `cl` against the PARENT
        // process's PATH (the captured environment only reaches the child), and vcvars64 itself
        // may grumble on stderr (a broken vswhere on ITS OWN PATH) while still configuring cl
        // correctly — so trust a direct probe of the resolved binary, not vcvars' chatter.
        val clExe = findOnCapturedPath(environment, "cl.exe") ?: return null
        if (!probes(listOf(clExe), environment)) return null
        return Toolchain("cl (MSVC via vswhere)", isMsvc = true, binary = clExe, environment = environment)
    }

    private fun findOnCapturedPath(
        environment: Map<String, String>,
        binary: String,
    ): String? =
        environment.entries
            .firstOrNull { it.key.equals("PATH", ignoreCase = true) }
            ?.value
            ?.splitToSequence(';')
            ?.filter { it.isNotBlank() }
            ?.map { File(it.trim(), binary) }
            ?.firstOrNull { it.isFile }
            ?.absolutePath

    /** A temp `.bat` (call vcvars64, then `set`) sidesteps cmd's nested-quote parsing. */
    private fun captureVcvarsEnvironment(vcvars: File): Map<String, String>? {
        val bat = Files.createTempFile("ktox-vcvars", ".bat").toFile()
        return try {
            bat.writeText("@echo off\r\ncall \"${vcvars.absolutePath}\" >nul 2>&1\r\nset\r\n")
            val (code, out) = runProcess(listOf("cmd", "/c", bat.absolutePath), emptyMap(), null, timeoutSeconds = 120)
            if (code != 0) return null
            val environment =
                out
                    .lineSequence()
                    .mapNotNull { line ->
                        val eq = line.indexOf('=')
                        if (eq > 0) line.substring(0, eq) to line.substring(eq + 1).trimEnd() else null
                    }.toMap()
            environment.takeIf { env -> env.keys.any { it.equals("INCLUDE", ignoreCase = true) } }
        } finally {
            bat.delete()
        }
    }

    private fun probes(
        command: List<String>,
        environment: Map<String, String>,
    ): Boolean = runCatching { runProcess(command, environment, null, timeoutSeconds = 30).first == 0 }.getOrDefault(false)

    private fun runProcess(
        command: List<String>,
        environment: Map<String, String>,
        workingDir: File?,
        timeoutSeconds: Long,
    ): Pair<Int, String> {
        val builder = ProcessBuilder(command).redirectErrorStream(true)
        workingDir?.let { builder.directory(it) }
        if (environment.isNotEmpty()) {
            builder.environment().clear()
            builder.environment().putAll(environment)
        }
        val process = builder.start()
        val output = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return -1 to "${command.first()} timed out after ${timeoutSeconds}s:\n$output"
        }
        return process.exitValue() to output
    }
}
