package com.isycat.ktox.cpp

import com.isycat.ktox.cpp.toolchain.ZigToolchain
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Compiles and checks emitted C++ with the compiler Gradle supplies: `zig c++`, from the Zig release [ZigToolchain]
 * resolves and unpacks. Every emitted header is self-describing (it includes `ktox-lib.hpp` and its cross-file
 * dependencies relative to the output root), so a per-file check with the output root on the include path is complete.
 * The checkCppOutput and compileCpp tasks and the test-side execution harness all compile through [Toolchain].
 */
object CppOutputChecker {
    /**
     * The compiler in the Zig release unpacked at [toolchainDir]. It builds what a target needs once (libc++,
     * compiler_rt, the C runtime) into [cacheDir], its global cache, so the first compile takes longer than the rest.
     * Nothing else is kept there: see [run].
     */
    class Toolchain(
        toolchainDir: File,
        private val cacheDir: File,
    ) {
        /** The `zig` driver; `zig c++` takes clang's command line. */
        val driver: File = ZigToolchain.executable(toolchainDir)

        val label: String = "zig c++ (${toolchainDir.name})"

        init {
            check(driver.isFile) { "ktox: no Zig compiler at $driver; the ${ZigToolchain.UNPACK_TASK} task supplies it" }
        }

        /**
         * Compiles the header [file] on its own into the throwaway [objectFile]. Zig's driver cannot run clang's
         * `-fsyntax-only`: it looks for the object clang never wrote and fails with FileNotFound on valid input. A
         * compile to an object is the same parse and semantic analysis, plus code generation, which only adds errors.
         */
        fun checkCommand(
            file: File,
            includeRoot: File,
            standard: String,
            objectFile: File,
        ): List<String> =
            listOf(
                driver.absolutePath, "c++", "-c", "-x", "c++", "-std=$standard",
                "-I", includeRoot.absolutePath, file.absolutePath, "-o", objectFile.absolutePath,
            )

        /** Compiles and links [mainCpp] into [exe]. */
        fun compileCommand(
            mainCpp: File,
            includeRoot: File,
            exe: File,
            standard: String,
        ): List<String> =
            listOf(
                driver.absolutePath, "c++", "-std=$standard", "-I", includeRoot.absolutePath,
                mainCpp.absolutePath, "-o", exe.absolutePath,
            )

        /**
         * Runs [command] with the compiler's caches; answers (exit code, merged output). A run past [timeoutSeconds] is
         * ended.
         *
         * What zig builds once per target goes to the shared [cacheDir], its GLOBAL cache, about 100 MB that every
         * later compile reuses. What it records of the files the run itself compiles - a manifest naming every header
         * each one read - goes to its LOCAL cache, which is made for the run and deleted with it: every check compiles
         * files at paths of their own, so no such record is ever asked for again. The local cache used to be [cacheDir]
         * too, which grew by a manifest per compile without end: 443,000 of them, 38 GB, in two weeks of test runs.
         */
        fun run(
            command: List<String>,
            workingDir: File?,
            timeoutSeconds: Long,
        ): Pair<Int, String> {
            val localCache = Files.createTempDirectory("ktox-zig-local").toFile()
            return try {
                runProcess(
                    command,
                    mapOf("ZIG_GLOBAL_CACHE_DIR" to cacheDir.absolutePath, "ZIG_LOCAL_CACHE_DIR" to localCache.absolutePath),
                    workingDir,
                    timeoutSeconds,
                )
            } finally {
                localCache.deleteRecursively()
            }
        }
    }

    /** The first error line for [file] (checked against [includeRoot] with [standard]), or null when it compiles clean. */
    fun checkFile(
        toolchain: Toolchain,
        file: File,
        includeRoot: File,
        standard: String,
    ): String? {
        val scratch = Files.createTempDirectory("ktox-cpp-check").toFile()
        val (code, output) =
            try {
                val objectFile = File(scratch, file.nameWithoutExtension + ".o")
                toolchain.run(toolchain.checkCommand(file, includeRoot, standard, objectFile), null, timeoutSeconds = 600)
            } finally {
                scratch.deleteRecursively()
            }
        if (code == 0) return null
        // clang writes `path:line:col: error: message`; a bare "error" also matches header names such as
        // `filesystem_error.h` in the include notes printed ahead of it.
        val lines = output.lineSequence()
        return lines.firstOrNull { ": error:" in it }
            ?: lines.firstOrNull { "error:" in it }
            ?: lines.firstOrNull { it.isNotBlank() }.orEmpty()
    }

    private fun runProcess(
        command: List<String>,
        environment: Map<String, String>,
        workingDir: File?,
        timeoutSeconds: Long,
    ): Pair<Int, String> {
        val builder = ProcessBuilder(command).redirectErrorStream(true)
        workingDir?.let { builder.directory(it) }
        builder.environment().putAll(environment)
        val process = builder.start()
        val output = StringBuilder()
        // Read on its own thread: the timeout has to fire even while the process holds its output open.
        val reader =
            Thread { process.inputStream.bufferedReader().use { output.append(it.readText()) } }
                .apply {
                    isDaemon = true
                    start()
                }
        val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) process.destroyForcibly()
        reader.join(5_000)
        if (!finished) return -1 to "${command.first()} timed out after ${timeoutSeconds}s:\n$output"
        return process.exitValue() to output.toString()
    }
}
