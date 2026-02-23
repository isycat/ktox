package com.isycat.ktox.lua

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import javax.inject.Inject

/**
 * Gradle task that executes a transpiled Lua entry-point file using the
 * system `lua` interpreter.
 *
 * The working directory is set to [luaDirectory] so that intra-project
 * `require()` paths (e.g. `require("math/Calculator")`) resolve correctly
 * relative to the generated Lua root.
 *
 * Configure the entry point via the `kotlinToLua` extension:
 * ```kotlin
 * kotlinToLua {
 *     luaEntryPoint.set("Main.lua")
 * }
 * ```
 * Then run: `./gradlew runLua`
 */
abstract class RunLuaTask @Inject constructor(
    private val execOperations: ExecOperations,
) : DefaultTask() {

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
            throw GradleException(
                "No Lua entry point configured. " +
                    "Set `kotlinToLua { luaEntryPoint.set(\"Main.lua\") }` in your build script."
            )
        }

        val dir = luaDirectory.get().asFile

        try {
            execOperations.exec { spec ->
                spec.workingDir(dir)
                spec.commandLine("lua", entryPoint)
            }
        } catch (e: Exception) {
            throw GradleException(
                "Failed to run '$entryPoint'. " +
                    "Make sure the Lua interpreter is installed and available on PATH.",
                e,
            )
        }
    }
}
