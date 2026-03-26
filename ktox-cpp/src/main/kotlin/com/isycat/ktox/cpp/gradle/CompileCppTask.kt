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

        val binary = File(outDir, "program")
        val std = cppStandard.get()

        val compiler = findCompiler()
        if (compiler == null) {
            val msg = "No C++ compiler found. Install g++ or clang++ to enable compileCpp."
            if (failOnCppErrors.get()) {
                error(msg)
            } else {
                logger.warn(msg)
                return
            }
        }

        val cmd =
            listOf(
                compiler,
                "-std=$std",
                "-I${includeDir.absolutePath}",
                mainCpp.absolutePath,
                "-o",
                binary.absolutePath,
            )
        logger.info("Compiling C++: ${cmd.joinToString(" ")}")

        val process =
            ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .start()
        // Read all output on the current thread; safe because redirectErrorStream(true) merges
        // stdout/stderr into a single stream, so there is no second un-consumed stream that
        // could cause the process to block and deadlock.
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()

        if (output.isNotBlank()) logger.info(output)

        if (exitCode != 0) {
            val msg = "C++ compilation failed (exit $exitCode):\n$output"
            if (failOnCppErrors.get()) error(msg) else logger.warn(msg)
        } else {
            logger.lifecycle("C++ compilation succeeded: ${binary.absolutePath}")
        }
    }

    private fun findCompiler(): String? {
        for (candidate in listOf("g++", "clang++")) {
            try {
                val probe =
                    ProcessBuilder(candidate, "--version")
                        .redirectErrorStream(true)
                        .start()
                probe.waitFor()
                if (probe.exitValue() == 0) return candidate
            } catch (_: Exception) {
                // not available
            }
        }
        return null
    }
}
