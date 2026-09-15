package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.cpp.CppOutputChecker
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Syntax-checks EVERY emitted `.hpp` in the output directory with `zig c++ -fsyntax-only` (parse and semantic analysis
 * only; nothing compiles to objects or links). Catches output that transpiled cleanly but no C++ compiler would accept.
 * Fails the build listing every offending file and its first error.
 *
 * The compiler is the Zig release Gradle supplies ([com.isycat.ktox.cpp.toolchain.ZigToolchain]), never one found on
 * the machine, so the check always runs and answers the same on every machine.
 *
 * Task id: `checkCppOutput` (wired into `check`).
 */
@DisableCachingByDefault(because = "fast local syntax check")
abstract class CheckCppOutputTask : DefaultTask() {
    /** The transpiler's output directory (every `.hpp` beneath it is checked; also the -I root). */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val cppDirectory: DirectoryProperty

    /** Language standard passed as `-std=` (same option the compile task uses). */
    @get:Input
    abstract val cppStandard: Property<String>

    /** The Zig release the check compiles with; it stands for [toolchainDirectory]'s thousands of files. */
    @get:Input
    abstract val toolchainVersion: Property<String>

    /** The unpacked Zig release. */
    @get:Internal
    abstract val toolchainDirectory: DirectoryProperty

    /** Where the compiler keeps what it builds once per target. */
    @get:Internal
    abstract val toolchainCacheDirectory: DirectoryProperty

    /**
     * Success marker: a task with no declared output is NEVER up-to-date, so this check
     * re-ran on every build including no-op builds. The marker makes gradle skip it
     * while the checked directory is unchanged.
     */
    @get:OutputFile
    abstract val markerFile: RegularFileProperty

    init {
        markerFile.convention(project.layout.buildDirectory.file("ktox/checkCppOutput.ok"))
    }

    @TaskAction
    fun check() {
        val dir = cppDirectory.get().asFile
        if (!dir.isDirectory) {
            logger.info("[ktox] checkCppOutput: no output directory at $dir — nothing to check")
            return
        }
        val toolchain = CppOutputChecker.Toolchain(toolchainDirectory.get().asFile, toolchainCacheDirectory.get().asFile)
        val failures = mutableListOf<String>()
        var checked = 0
        dir
            .walkTopDown()
            .filter { it.isFile && it.extension == "hpp" }
            .forEach { file ->
                checked++
                CppOutputChecker.checkFile(toolchain, file, dir, cppStandard.get())?.let { error ->
                    failures += "${file.relativeTo(dir).path}: $error"
                }
            }
        if (failures.isNotEmpty()) {
            throw GradleException(
                "checkCppOutput: ${failures.size} of $checked emitted C++ file(s) failed the syntax check:\n" +
                    failures.joinToString("\n") { "  - $it" },
            )
        }
        markerFile.get().asFile.apply {
            parentFile?.mkdirs()
            writeText("checked=$checked")
        }
        logger.lifecycle("[ktox] checkCppOutput: $checked C++ file(s) parse clean under ${toolchain.label}")
    }
}
