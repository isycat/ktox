package com.isycat.ktox.cpp

import com.isycat.ktox.cpp.toolchain.ZigToolchain
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals

/**
 * Compile-and-run contract harness for emitted C++ — this backend's twin of the LuaJ and V8
 * runtime suites. Golden tests pin what the emitter WRITES; only executing the output pins what
 * it MEANS, and the lazy-memo defects this harness was built for answered wrong values with
 * exit 0.
 *
 * The compiler is the Zig release Gradle supplies the test JVM (gradle/ktox-zig.gradle.kts), the
 * same `zig c++` the checkCppOutput and compileCpp tasks run. A test JVM without it fails; the
 * suite never skips.
 */
object CppExecutionHarness {
    val toolchain: CppOutputChecker.Toolchain by lazy {
        CppOutputChecker.Toolchain(File(requiredProperty("ktox.zig.dir")), File(requiredProperty("ktox.zig.cache")))
    }

    /** ktox-lib.hpp from the test classpath, precompiled beside itself once per test JVM: `-include-pch` it with `-I` its directory. */
    val precompiledRuntime: File by lazy {
        val dir = Files.createTempDirectory("ktox-cpp-pch").toFile()
        Runtime.getRuntime().addShutdownHook(Thread { dir.deleteRecursively() })
        val runtime = File(dir, "ktox-lib.hpp")
        val resource = CppExecutionHarness::class.java.getResourceAsStream("/ktox-lib.hpp") ?: error("ktox-lib.hpp is not on the test classpath")
        resource.use { runtime.writeBytes(it.readBytes()) }
        val pch = File(dir, "ktox-lib.hpp.pch")
        val tc = toolchain
        val (code, log) =
            tc.run(
                listOf(tc.driver.absolutePath, "c++", "-x", "c++-header", "-std=c++20", runtime.absolutePath, "-o", pch.absolutePath),
                dir,
                timeoutSeconds = 900,
            )
        check(code == 0) { "ktox: ktox-lib.hpp does not precompile:${System.lineSeparator()}$log" }
        pch
    }

    /** A system property gradle/ktox-zig.gradle.kts sets on the test JVM. */
    fun requiredProperty(name: String): String =
        checkNotNull(System.getProperty(name)) { "ktox: the test JVM has no `$name`; gradle/ktox-zig.gradle.kts supplies it" }

    /**
     * Transpiles [source], compiles it against ktox-lib.hpp, runs it, and asserts that
     * `probe()` printed [expected]. The compile log and the emitted header ride along in every
     * failure message — a wrong value with no emission in sight is undiagnosable.
     *
     * [prelude] is C++ written ABOVE the emitted code, for a probe whose Kotlin binds something the host declares: a
     * `@NativeName` enum's constants are the host's, and the emitted code reads them by name.
     */
    fun assertProbe(
        source: String,
        expected: String,
        prelude: String = "",
    ) {
        val tc = toolchain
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
            File(dir, "Snippet.hpp").writeText(if (prelude.isBlank()) cpp else prelude.trimIndent() + "\n" + cpp)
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
            val exe = ZigToolchain.programFile(dir, "probe")
            // The first compile under a fresh cache builds libc++ and the C runtime for the target.
            val (compileCode, compileLog) =
                tc.run(tc.compileCommand(mainCpp, dir, exe, "c++20"), dir, timeoutSeconds = 900)
            assertEquals(0, compileCode, "C++ compile failed (${tc.label}):\n$compileLog\n--- Snippet.hpp ---\n$cpp")
            val (runCode, runOut) = tc.run(listOf(exe.absolutePath), dir, timeoutSeconds = 60)
            // Expected-correct output only, never a specific wrong value: the defects this suite
            // pins dereference an empty std::optional, and what THAT answers is the runtime's whim.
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
