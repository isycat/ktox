package com.isycat.ktox.cpp

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

/**
 * Compile-and-run contract harness for emitted C++ — this backend's twin of the luaj and node
 * runtime suites. Golden tests pin what the emitter WRITES; only executing the output pins what
 * it MEANS, and the lazy-memo defects this harness was built for answered wrong values with
 * exit 0.
 *
 * Toolchain discovery (once per JVM): `g++`, then `clang++`, then `cl` on PATH, then — Windows
 * only — vswhere → vcvars64. The vcvars route resolves the environment ONCE (a temp `.bat`
 * calling vcvars64 then `set`) and invokes `cl.exe` directly with the captured variables, so
 * each test skips the multi-second vcvars startup. No toolchain at all skips the suite via
 * [assumeTrue] — the same accepted blind spot as the node/luaj harnesses.
 */
object CppExecutionHarness {
    /** One resolved compiler. [environment] replaces the process env when non-empty (MSVC's vcvars). */
    class Toolchain(
        val label: String,
        private val environment: Map<String, String>,
        private val command: (mainCpp: File, includeDir: File, exe: File) -> List<String>,
    ) {
        fun compile(
            mainCpp: File,
            includeDir: File,
            exe: File,
        ): Pair<Int, String> = runProcess(command(mainCpp, includeDir, exe), environment, includeDir, timeoutSeconds = 300)

        fun runBinary(exe: File): Pair<Int, String> =
            runProcess(listOf(exe.absolutePath), environment, exe.parentFile, timeoutSeconds = 60)
    }

    private val isWindows = System.getProperty("os.name").startsWith("Windows")

    val toolchain: Toolchain? by lazy { discover() }

    /**
     * Transpiles [source], compiles it against ktox-lib.hpp, runs it, and asserts that
     * `probe()` printed [expected]. The compile log and the emitted header ride along in every
     * failure message — a wrong value with no emission in sight is undiagnosable.
     */
    fun assertProbe(
        source: String,
        expected: String,
    ) {
        val tc = toolchain
        assumeTrue("no C++ toolchain (g++/clang++/cl/vswhere) — skipping the C++ runtime contract", tc != null)
        checkNotNull(tc)
        val dir = Files.createTempDirectory("ktox-cpp-exec").toFile()
        try {
            val transpiler = KotlinToCppTranspiler()
            val cpp =
                try {
                    val kt = File(dir, "Test.kt").apply { writeText(source.trimIndent()) }
                    transpiler.transpile(kt, allSourceFiles = listOf(kt))
                } finally {
                    transpiler.close()
                }
            File(dir, "Snippet.hpp").writeText(cpp)
            materializeRuntime(dir)
            // The same main-generation shape as CompileCppTask, printing the probe's answer.
            val mainCpp =
                File(dir, "main.cpp").apply {
                    writeText(
                        """
                        |#include <iostream>
                        |#include "Snippet.hpp"
                        |int main() {
                        |    std::cout << probe();
                        |    return 0;
                        |}
                        |
                        """.trimMargin(),
                    )
                }
            val exe = File(dir, if (isWindows) "probe.exe" else "probe")
            val (compileCode, compileLog) = tc.compile(mainCpp, dir, exe)
            assertEquals(0, compileCode, "C++ compile failed (${tc.label}):\n$compileLog\n--- Snippet.hpp ---\n$cpp")
            val (runCode, runOut) = tc.runBinary(exe)
            // Expected-correct output only, never a specific wrong value: the defects this suite
            // pins dereference an empty std::optional, and what THAT answers is the CRT's whim.
            assertEquals(expected, runOut.trim(), "probe() under ${tc.label} (exit $runCode):\n--- Snippet.hpp ---\n$cpp")
            assertEquals(0, runCode, "probe() exited non-zero under ${tc.label}:\n$runOut")
        } finally {
            dir.deleteRecursively()
        }
    }

    /** ktox-lib.hpp comes from the test classpath — no path assumptions about the repo layout. */
    private fun materializeRuntime(dir: File) {
        val resource =
            javaClass.getResourceAsStream("/ktox-lib.hpp")
                ?: error("ktox-lib.hpp is not on the test classpath")
        resource.use { File(dir, "ktox-lib.hpp").writeBytes(it.readBytes()) }
    }

    private fun discover(): Toolchain? {
        for (cxx in listOf("g++", "clang++")) {
            if (probes(listOf(cxx, "--version"), emptyMap())) return gccStyle(cxx, emptyMap())
        }
        if (probes(listOf("cl"), emptyMap())) return msvc("cl", emptyMap())
        return if (isWindows) msvcViaVswhere() else null
    }

    private fun gccStyle(
        cxx: String,
        environment: Map<String, String>,
    ) = Toolchain(cxx, environment) { mainCpp, includeDir, exe ->
        listOf(cxx, "-std=c++17", "-I", includeDir.absolutePath, mainCpp.absolutePath, "-o", exe.absolutePath)
    }

    private fun msvc(
        clExe: String,
        environment: Map<String, String>,
    ) = Toolchain("cl (MSVC)", environment) { mainCpp, includeDir, exe ->
        // /permissive- keeps MSVC close to the GCC semantics the other discovery arms use;
        // /Fo drops the .obj into the temp dir instead of the working directory.
        listOf(
            clExe, "/nologo", "/EHsc", "/std:c++17", "/permissive-",
            "/I", includeDir.absolutePath,
            mainCpp.absolutePath,
            "/Fe:${exe.absolutePath}",
            "/Fo${includeDir.absolutePath}\\",
        )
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
        return msvc(clExe, environment)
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
