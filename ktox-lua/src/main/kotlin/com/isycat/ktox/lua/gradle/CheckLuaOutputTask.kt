package com.isycat.ktox.lua.gradle

import com.isycat.ktox.lua.LuaOutputChecker
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Compile-checks EVERY `.lua` file in the output directory (transpiled files AND copied runtime
 * libraries) with the bundled LuaJ compiler — load only, nothing executes. Catches emitted output
 * that transpiled cleanly but cannot actually be loaded by a Lua VM: invalid statement shapes
 * (`return x = y`), operators from a newer Lua than the target (5.3 bitwise under a 5.1 runtime),
 * truncated or corrupt files. Fails the build listing every offending file and its parse error.
 *
 * Task id: `checkLuaOutput` (wired into `check`).
 */
@DisableCachingByDefault(because = "fast local parse check")
abstract class CheckLuaOutputTask : DefaultTask() {
    /** The transpiler's output directory (every `.lua` beneath it is checked). */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val luaDirectory: DirectoryProperty

    /**
     * Success marker: a task with no declared output is NEVER up-to-date, so this check
     * re-ran on every build including no-op builds. The marker makes gradle skip it
     * while the checked directory is unchanged.
     */
    @get:OutputFile
    abstract val markerFile: RegularFileProperty

    init {
        markerFile.convention(project.layout.buildDirectory.file("ktox/checkLuaOutput.ok"))
    }

    @TaskAction
    fun check() {
        val dir = luaDirectory.get().asFile
        if (!dir.isDirectory) {
            logger.info("[ktox] checkLuaOutput: no output directory at $dir — nothing to check")
            return
        }
        val failures = mutableListOf<String>()
        var checked = 0
        dir
            .walkTopDown()
            .filter { it.isFile && it.extension == "lua" }
            .forEach { file ->
                checked++
                // Compile only — the chunk is never called, so requires/globals don't resolve.
                LuaOutputChecker.checkFile(file)?.let { error ->
                    failures += "${file.relativeTo(dir).path}: $error"
                }
            }
        if (failures.isNotEmpty()) {
            throw GradleException(
                "checkLuaOutput: ${failures.size} of $checked emitted Lua file(s) failed to compile:\n" +
                    failures.joinToString("\n") { "  - $it" },
            )
        }
        markerFile.get().asFile.apply {
            parentFile?.mkdirs()
            writeText("checked=$checked")
        }
        logger.lifecycle("[ktox] checkLuaOutput: $checked Lua file(s) compile clean")
    }
}
