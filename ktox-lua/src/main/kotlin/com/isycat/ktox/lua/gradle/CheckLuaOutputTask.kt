package com.isycat.ktox.lua.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.luaj.vm2.LuaError
import org.luaj.vm2.lib.jse.JsePlatform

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

    @TaskAction
    fun check() {
        val dir = luaDirectory.get().asFile
        if (!dir.isDirectory) {
            logger.info("[ktox] checkLuaOutput: no output directory at $dir — nothing to check")
            return
        }
        val globals = JsePlatform.standardGlobals()
        val failures = mutableListOf<String>()
        var checked = 0
        dir
            .walkTopDown()
            .filter { it.isFile && it.extension == "lua" }
            .forEach { file ->
                checked++
                try {
                    // Compile only — the chunk is never called, so requires/globals don't resolve.
                    globals.load(file.readText(), "@${file.relativeTo(dir).path}")
                } catch (e: LuaError) {
                    failures += "${file.relativeTo(dir).path}: ${e.message?.lineSequence()?.firstOrNull()}"
                }
            }
        if (failures.isNotEmpty()) {
            throw GradleException(
                "checkLuaOutput: ${failures.size} of $checked emitted Lua file(s) failed to compile:\n" +
                    failures.joinToString("\n") { "  - $it" },
            )
        }
        logger.lifecycle("[ktox] checkLuaOutput: $checked Lua file(s) compile clean")
    }
}
