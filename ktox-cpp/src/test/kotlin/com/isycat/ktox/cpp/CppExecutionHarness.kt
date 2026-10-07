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
     * Transpiles each of [files] (a file name to its Kotlin) against all of them, includes every emitted header into one
     * translation unit, as a program's build includes them, compiles it against ktox-lib.hpp, runs it, and asserts that
     * [printed] (a C++ expression over the files' functions, `demo::first() + demo::second()`) printed [expected]. A
     * program's files of one package share their namespace there, which a one-file probe never shows.
     */
    fun assertProgram(
        files: Map<String, String>,
        printed: String,
        expected: String,
    ) {
        val tc = toolchain
        val dir = Files.createTempDirectory("ktox-cpp-exec").toFile()
        try {
            val sources = files.map { (name, text) -> File(dir, name).apply { writeText(text.trimIndent()) } }
            val transpiler = KotlinToCppTranspiler()
            val headers =
                try {
                    sources.map { kt -> kt.nameWithoutExtension + ".hpp" to transpiler.transpile(kt, allSourceFiles = sources) }
                } finally {
                    transpiler.close()
                }
            val main =
                headers.joinToString("") { (name, _) -> "#include \"$name\"\n" } +
                    "#include <iostream>\nint main() {\n    std::cout << $printed;\n    return 0;\n}\n"
            val emitted = headers.joinToString("\n") { (name, cpp) -> "--- $name ---\n$cpp" }
            val (compileCode, compileLog, runCode, runOut) =
                CppRunCache.answer("program", listOf(main) + headers.map { it.second }) {
                    headers.forEach { (name, cpp) -> File(dir, name).writeText(cpp) }
                    val mainCpp = File(dir, "main.cpp").apply { writeText(main) }
                    val exe = ZigToolchain.programFile(dir, "program")
                    val pch = precompiledRuntime
                    val command =
                        listOf(
                            tc.driver.absolutePath, "c++", "-std=c++20", "-include-pch", pch.absolutePath,
                            "-I", pch.parentFile.absolutePath, "-I", dir.absolutePath, mainCpp.absolutePath, "-o", exe.absolutePath,
                        )
                    val (code, log) = tc.run(command, dir, timeoutSeconds = 900)
                    if (code != 0) {
                        listOf(code.toString(), CppRunCache.capped(log), "", "")
                    } else {
                        val (exit, printed) = tc.run(listOf(exe.absolutePath), dir, timeoutSeconds = 60)
                        listOf("0", "", exit.toString(), printed)
                    }
                }
            assertEquals("0", compileCode, "C++ compile failed (${tc.label}):\n$compileLog\n$emitted")
            assertEquals(expected, runOut.trim(), "$printed under ${tc.label} (exit $runCode):\n$emitted")
            assertEquals("0", runCode, "$printed exited non-zero under ${tc.label}:\n$runOut")
        } finally {
            dir.deleteRecursively()
        }
    }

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
            val snippet = if (prelude.isBlank()) cpp else prelude.trimIndent() + "\n" + cpp
            // The same main-generation shape as CompileCppTask, printing the probe's answer.
            val main =
                """
                |#include <iostream>
                |#include "Snippet.hpp"
                |int main() {
                |    std::cout << probe();
                |    return 0;
                |}
                |
                """.trimMargin()
            // What this program compiled and ran to the last time it was emitted (CppRunCache).
            val (compileCode, compileLog, runCode, runOut) =
                CppRunCache.answer("probe", listOf(snippet, main)) {
                    File(dir, "Snippet.hpp").writeText(snippet)
                    val mainCpp = File(dir, "main.cpp").apply { writeText(main) }
                    val exe = ZigToolchain.programFile(dir, "probe")
                    // Against ktox-lib.hpp precompiled once per test JVM, as the emission check compiles: the header
                    // was most of each compile. The first compile under a fresh cache builds libc++ and the C runtime.
                    val pch = precompiledRuntime
                    val command =
                        listOf(
                            tc.driver.absolutePath, "c++", "-std=c++20", "-include-pch", pch.absolutePath,
                            "-I", pch.parentFile.absolutePath, "-I", dir.absolutePath, mainCpp.absolutePath, "-o", exe.absolutePath,
                        )
                    val (code, log) = tc.run(command, dir, timeoutSeconds = 900)
                    if (code != 0) {
                        listOf(code.toString(), CppRunCache.capped(log), "", "")
                    } else {
                        val (exit, printed) = tc.run(listOf(exe.absolutePath), dir, timeoutSeconds = 60)
                        listOf("0", "", exit.toString(), printed)
                    }
                }
            assertEquals("0", compileCode, "C++ compile failed (${tc.label}):\n$compileLog\n--- Snippet.hpp ---\n$cpp")
            // Expected-correct output only, never a specific wrong value: the defects this suite
            // pins dereference an empty std::optional, and what THAT answers is the runtime's whim.
            assertEquals(expected, runOut.trim(), "probe() under ${tc.label} (exit $runCode):\n--- Snippet.hpp ---\n$cpp")
            assertEquals("0", runCode, "probe() exited non-zero under ${tc.label}:\n$runOut")
        } finally {
            dir.deleteRecursively()
        }
    }
}
