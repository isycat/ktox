package com.isycat.ktox.cpp

import com.isycat.ktox.core.KtoxEmissionVerifier
import com.isycat.ktox.core.KtoxEmittedFile
import java.io.File
import java.nio.file.Files

/**
 * Compiles every C++ header a test emits with the `zig c++` the build supplies ([CppExecutionHarness.toolchain]), against
 * the ktox-lib.hpp on the test classpath: the header on its own, to an object, as the checkCppOutput task compiles a
 * consumer's output. ktox-lib.hpp is precompiled once per test JVM, which halves each compile.
 *
 * Two kinds of header are not compiled here, because each compiles only beside something no test emits: one that
 * includes another header of its program (`#include "cpp/Base.hpp"`), when a test transpiles one file of a two-file
 * program, and one whose program binds declarations its host provides ([KtoxEmittedFile.bindsHost]: `external`,
 * `@NativeName`, a host literal), which name what only the host program declares. lua and JS parse both.
 */
class CppEmissionVerifier : KtoxEmissionVerifier {
    override val language: String = "cpp"

    override fun problemIn(file: KtoxEmittedFile): String? {
        // What the host declares compiles only in the host: a binding test pins the names it writes, not their declarations.
        if (file.bindsHost) return null
        val programIncludes = INCLUDE.findAll(file.text).map { it.groupValues[1] }.filter { it != RUNTIME }.toList()
        if (programIncludes.isNotEmpty()) return null
        val headerName = file.sourceName.substringBeforeLast('.') + ".hpp"
        // What this header compiled to the last time it was emitted (CppRunCache): the same text compiles the same way.
        val (code, log) =
            CppRunCache.answer("emission", listOf(file.dialect, headerName, file.text)) {
                val tc = CppExecutionHarness.toolchain
                val dir = Files.createTempDirectory("ktox-cpp-emission").toFile()
                try {
                    val header = File(dir, headerName).apply { writeText(file.text) }
                    val command =
                        listOf(
                            tc.driver.absolutePath, "c++", "-c", "-x", "c++", "-std=${file.dialect}",
                            "-include-pch", CppExecutionHarness.precompiledRuntime.absolutePath,
                            "-I", CppExecutionHarness.precompiledRuntime.parentFile.absolutePath,
                            header.absolutePath, "-o", File(dir, "emission.o").absolutePath,
                        )
                    val (exit, output) = tc.run(command, dir, timeoutSeconds = 600)
                    // 128 and up is the signal that ended it (a run stopped half way): no verdict on the header, and kept as
                    // one it failed every later run.
                    check(exit < 128) { "the compiler was stopped (exit $exit) while it read $headerName" }
                    listOf(exit.toString(), CppRunCache.capped(output))
                } finally {
                    dir.deleteRecursively()
                }
            }
        if (code == "0") return null
        val lines = log.lineSequence()
        return (lines.firstOrNull { ": error:" in it } ?: lines.firstOrNull { it.isNotBlank() }.orEmpty()) +
            System.lineSeparator() + log
    }

    private companion object {
        const val RUNTIME = "ktox-lib.hpp"

        val INCLUDE = Regex("^#include \"([^\"]+)\"", RegexOption.MULTILINE)
    }
}
