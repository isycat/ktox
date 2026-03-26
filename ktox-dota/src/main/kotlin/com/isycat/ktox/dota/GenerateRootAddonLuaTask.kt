package com.isycat.ktox.dota

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

/**
 * Generates a minimal `addon_game_mode.lua` entry-point file that requires the addon's
 * Lua entry point (derived from [DotaAddonExtension] via the child project's
 * `kotlinToLua.luaEntryPoint`).
 *
 * The generated file is placed at `<stagedVscriptsDir>/addon_game_mode.lua` and is
 * controlled by [DotaAddonExtension.generateRootAddonLuaFile].
 */
@CacheableTask
abstract class GenerateRootAddonLuaTask : DefaultTask() {
    /**
     * The Lua entry-point filename (e.g. `"Main.lua"`).  The `.lua` suffix is stripped
     * automatically before writing the `require()` call.
     *
     * Wired from `kotlinToLua.luaEntryPoint` of the `:lua` sub-project by
     * [DotaAddonPlugin].
     */
    @get:Input
    @get:Optional
    abstract val luaEntryPoint: Property<String>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val rawEntry = luaEntryPoint.getOrElse("")
        val requireTarget = rawEntry.removeSuffix(".lua")

        val file = outputFile.get().asFile
        file.parentFile.mkdirs()

        file.writeText(
            """
            -- generated
            require("$requireTarget")
            """.trimIndent(),
        )
    }
}
