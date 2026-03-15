package com.isycat.ktox.lua.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.DebugLib
import org.luaj.vm2.lib.OneArgFunction
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File

/**
 * Gradle task that executes a transpiled Lua entry-point file using the
 * bundled LuaJ interpreter (pure-JVM Lua 5.2 — no system `lua` required).
 *
 * [luaDirectory] is used as the Lua package root so that intra-project
 * `require()` paths (e.g. `require("math/Calculator")`) resolve correctly
 * to `<luaDirectory>/math/Calculator.lua`.
 *
 * Configure the entry point via the `kotlinToLua` extension:
 * ```kotlin
 * kotlinToLua {
 *     luaEntryPoint.set("Main.lua")
 * }
 * ```
 * Then run: `./gradlew runLua`
 */
@DisableCachingByDefault
abstract class RunLuaTask : DefaultTask() {
    /**
     * The Lua file to execute, relative to [luaDirectory].
     * Must be set explicitly — there is no default entry point.
     */
    @get:Input
    abstract val luaEntryPoint: Property<String>

    /**
     * Root directory containing the generated `.lua` files.
     * Defaults to the same output directory used by [TranspileKotlinToLuaTask].
     */
    @get:Internal
    abstract val luaDirectory: DirectoryProperty

    init {
        // Always execute — running a script has observable side effects.
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun run() {
        val entryPoint = luaEntryPoint.orNull
        if (entryPoint.isNullOrBlank()) {
            logger.warn(
                "No Lua entry point configured — skipping runLua. " +
                    "Set `kotlinToLua { luaEntryPoint.set(\"Main.lua\") }` in your build script.",
            )
            return
        }

        val dir = luaDirectory.get().asFile
        val scriptFile = dir.resolve(entryPoint)
        if (!scriptFile.exists()) {
            throw GradleException(
                "Lua entry point '$entryPoint' not found in ${dir.absolutePath}",
            )
        }

        val globals = JsePlatform.standardGlobals()

        // Replace the default file-based package searcher (index 2 in
        // package.searchers) with a version that reads files fully into memory
        // before loading.  LuaJ's built-in loader wraps a FileInputStream that
        // only gets closed when the chunk is GC'd — keeping the file locked on
        // Windows and leaking OS file-descriptor slots on every require() call.
        val luaDir = dir
        val searchers = globals["package"]["searchers"]
        searchers.rawset(
            2,
            object : OneArgFunction() {
                override fun call(modName: LuaValue): LuaValue {
                    // Replace forward slashes with the OS separator so that
                    // "math/Calculator" → "math/Calculator.lua" on Unix
                    //                   → "math\Calculator.lua" on Windows.
                    val moduleRelPath = modName.tojstring().replace('/', File.separatorChar)
                    val file =
                        luaDir.resolve("$moduleRelPath.lua").takeIf { it.exists() }
                            ?: luaDir
                                .resolve("$moduleRelPath${File.separatorChar}init.lua")
                                .takeIf { it.exists() }
                            ?: return valueOf("\n\tno file '${luaDir.absolutePath}/$moduleRelPath.lua'")
                    val source = file.readText()
                    return globals.load(source, "@${file.name}")
                }
            },
        )

        // Append the generated Lua directory to the package search path so that
        // require("math/Calculator") resolves to <dir>/math/Calculator.lua
        // without discarding any default paths LuaJ already has.
        val existingPath = globals["package"]["path"].tojstring()
        globals["package"]["path"] = LuaValue.valueOf("$existingPath;${dir.absolutePath}/?.lua")

        // Kotlin code typically calls println(); alias it to Lua's print().
        globals["println"] = globals["print"]

        // Read the script into memory first so the file handle is released
        // before execution begins (avoids file-locking issues on Windows).
        globals.load(DebugLib())
        try {
            globals.load(scriptFile.readText(), "@${scriptFile.name}").call()
        } catch (e: LuaError) {
            throw globals
                .get("debug")
                .get("traceback")
                .call(LuaValue.valueOf(e.message), LuaValue.valueOf(2))
                .let { LuaError(it) }
        }
    }
}
