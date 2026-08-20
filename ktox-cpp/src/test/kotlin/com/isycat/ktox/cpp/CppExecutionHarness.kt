package com.isycat.ktox.cpp

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals

/**
 * Compile-and-run contract harness for emitted C++ — this backend's twin of the luaj and node
 * runtime suites. Golden tests pin what the emitter WRITES; only executing the output pins what
 * it MEANS, and the lazy-memo defects this harness was built for answered wrong values with
 * exit 0.
 *
 * Toolchain discovery is [CppOutputChecker.toolchain] — the same g++ → clang++ → cl → vswhere
 * chain the checkCppOutput and compileCpp tasks use, so the harness exercises exactly the
 * toolchain a consumer's build would. No toolchain at all skips the suite via [assumeTrue] — the
 * same accepted blind spot as the node/luaj harnesses.
 */
object CppExecutionHarness {
    private val isWindows = System.getProperty("os.name").startsWith("Windows")

    val toolchain: CppOutputChecker.Toolchain? get() = CppOutputChecker.toolchain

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
            val (compileCode, compileLog) =
                tc.run(tc.compileCommand(mainCpp, dir, exe, "c++17"), dir, timeoutSeconds = 300)
            assertEquals(0, compileCode, "C++ compile failed (${tc.label}):\n$compileLog\n--- Snippet.hpp ---\n$cpp")
            val (runCode, runOut) = tc.run(listOf(exe.absolutePath), dir, timeoutSeconds = 60)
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
}
