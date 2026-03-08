package com.isycat.ktox.cpp.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * Gradle task that compiles the generated C++ headers with a system C++ compiler to
 * verify the transpiler output is valid, compilable C++17.
 *
 * The task:
 * 1. Locates a C++ compiler (`g++`, `c++`, or `clang++`).
 * 2. Writes a minimal compilation-check `.cpp` file in the Gradle build tmp directory
 *    that includes the generated entry-point header (`Main.hpp`) or, if that does not
 *    exist, all generated headers.
 * 3. Compiles that file with `-std=c++17`.
 * 4. Fails the build (or emits a warning, depending on [failOnErrors]) when the compiler
 *    exits with a non-zero status.
 */
abstract class CompileCppTask : DefaultTask() {

    /** The directory that contains the generated C++ headers produced by [TranspileKotlinToCppTask]. */
    @get:InputDirectory
    abstract val outputDirectory: DirectoryProperty

    /**
     * When `true` (the default) a compiler error causes the Gradle build to fail.
     * Set to `false` to demote compiler errors to warnings.
     */
    @get:Input
    abstract val failOnErrors: Property<Boolean>

    /**
     * The C++ standard to pass to the compiler (e.g. `"c++17"`).  Defaults to `"c++17"`.
     */
    @get:Input
    @get:Optional
    abstract val cppStandard: Property<String>

    @TaskAction
    fun compileCpp() {
        val outDir = outputDirectory.get().asFile
        if (!outDir.exists() || outDir.walkTopDown().none { it.extension == "hpp" }) {
            logger.lifecycle("ktox: No generated C++ headers found — skipping C++ compilation check.")
            return
        }

        val compiler = findCompiler()
        if (compiler == null) {
            val msg = "ktox: No C++ compiler found (tried: g++, c++, clang++). " +
                "Cannot verify generated C++ output."
            if (failOnErrors.get()) throw GradleException(msg)
            logger.warn(msg)
            return
        }

        val std = cppStandard.getOrElse("c++17")
        val tmpDir = project.layout.buildDirectory.dir("tmp/ktox-cpp-check").get().asFile
        tmpDir.mkdirs()

        val checkFile = File(tmpDir, "compile_check.cpp")
        checkFile.writeText(buildCheckSource(outDir))

        val outputBinary = File(tmpDir, "compile_check_out")
        val result = runCatching {
            ProcessBuilder(compiler, "-std=$std", "-I", outDir.absolutePath,
                checkFile.absolutePath, "-o", outputBinary.absolutePath)
                .redirectErrorStream(true)
                .start()
                .also { it.waitFor() }
        }.getOrElse { e ->
            val msg = "ktox: Failed to invoke C++ compiler '$compiler': ${e.message}"
            if (failOnErrors.get()) throw GradleException(msg)
            logger.warn(msg)
            checkFile.delete()
            return
        }

        val compilerOutput = result.inputStream.bufferedReader().readText()
        val exitCode = result.exitValue()
        outputBinary.delete()

        if (exitCode != 0) {
            // Leave checkFile on disk so the developer can inspect what was compiled.
            val msg = "ktox: Generated C++ failed to compile with $compiler -std=$std:\n" +
                "  Check file: ${checkFile.absolutePath}\n$compilerOutput"
            if (failOnErrors.get()) throw GradleException(msg)
            logger.warn(msg)
        } else {
            checkFile.delete()
            if (compilerOutput.isNotBlank()) {
                logger.warn("ktox: C++ compilation produced warnings:\n$compilerOutput")
            }
            logger.lifecycle("ktox: Generated C++ compiled successfully ($compiler -std=$std).")
        }
    }

    /**
     * Builds the content of the compilation-check `.cpp` file.
     *
     * If `Main.hpp` exists in the output directory, it is used as the single
     * include (it transitively includes all other generated headers).  Otherwise
     * every `.hpp` file (except `ktox-lib.hpp`) is included individually.
     */
    private fun buildCheckSource(outDir: File): String {
        val mainHpp = File(outDir, "Main.hpp")
        return if (mainHpp.exists()) {
            // Use the generated entry-point header; provide a C main() so the
            // compiler can perform a complete link check as well.
            "#include \"Main.hpp\"\nint main() { return 0; }\n"
        } else {
            outDir.walkTopDown()
                .filter { it.extension == "hpp" && it.name != "ktox-lib.hpp" }
                .sorted()
                .joinToString("\n") {
                    "#include \"${it.relativeTo(outDir).invariantSeparatorsPath}\""
                } + "\n"
        }
    }

    /**
     * Searches `PATH` for a usable C++ compiler.  Returns the first found, or
     * `null` if none is available.
     */
    private fun findCompiler(): String? {
        for (candidate in listOf("g++", "c++", "clang++")) {
            try {
                val proc = ProcessBuilder(candidate, "--version")
                    .redirectErrorStream(true)
                    .start()
                proc.waitFor()
                if (proc.exitValue() == 0) return candidate
            } catch (e: java.io.IOException) {
                // Compiler not on PATH — try next candidate.
                logger.debug("ktox: Compiler candidate '$candidate' not found: ${e.message}")
            }
        }
        return null
    }
}
