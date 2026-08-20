package com.isycat.ktox.cpp.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

@DisableCachingByDefault(
    because = "Invokes an external C++ compiler whose outputs depend on the installed toolchain, not just the inputs",
)
abstract class CompileCppTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val inputDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Input
    @get:Optional
    abstract val mainFunction: Property<String>

    @get:Input
    @get:Optional
    abstract val mainHeader: Property<String>

    @get:Input
    abstract val cppStandard: Property<String>

    @get:Input
    abstract val failOnCppErrors: Property<Boolean>

    @TaskAction
    fun compile() {
        val mainFn = mainFunction.orNull?.takeIf { it.isNotBlank() } ?: return
        val header = mainHeader.orNull?.takeIf { it.isNotBlank() } ?: "Main.hpp"
        val includeDir = inputDirectory.get().asFile
        val outDir = outputDirectory.get().asFile
        outDir.mkdirs()

        val mainCpp = File(outDir, "main.cpp")
        mainCpp.writeText(
            """
            |#include "$header"
            |int main() {
            |    $mainFn();
            |    return 0;
            |}
            |
            """.trimMargin(),
        )

        // Toolchain discovery lives in CppOutputChecker (single source of truth, shared with
        // checkCppOutput and the test-side execution harness) — including the MSVC arms.
        val toolchain = com.isycat.ktox.cpp.CppOutputChecker.toolchain
        if (toolchain == null) {
            val msg = "No C++ compiler found. Install g++, clang++, or MSVC to enable compileCpp."
            if (failOnCppErrors.get()) {
                error(msg)
            } else {
                logger.warn(msg)
                return
            }
        }

        val binary = File(outDir, if (toolchain.isMsvc) "program.exe" else "program")
        val cmd = toolchain.compileCommand(mainCpp, includeDir, binary, cppStandard.get())
        logger.info("Compiling C++ (${toolchain.label}): ${cmd.joinToString(" ")}")

        val (exitCode, output) = toolchain.run(cmd, outDir, timeoutSeconds = 600)

        if (output.isNotBlank()) logger.info(output)

        if (exitCode != 0) {
            val msg = "C++ compilation failed (exit $exitCode):\n$output"
            if (failOnCppErrors.get()) error(msg) else logger.warn(msg)
        } else {
            logger.lifecycle("C++ compilation succeeded: ${binary.absolutePath}")
        }
    }
}
