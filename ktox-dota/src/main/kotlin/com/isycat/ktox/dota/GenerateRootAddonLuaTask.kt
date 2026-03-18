package com.isycat.ktox.dota

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

/**
 * Generates a minimal `addon_game_mode.lua` entry-point file that delegates to `addon_init`.
 *
 * The generated file is placed at `<stagedVscriptsDir>/addon_game_mode.lua` and is
 * controlled by [DotaAddonExtension.generateRootAddonLuaFile].
 */
@CacheableTask
abstract class GenerateRootAddonLuaTask : DefaultTask() {

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val file = outputFile.get().asFile
        file.parentFile.mkdirs()

        file.writeText(
            """
            -- generated
            require("addon_init")
            """.trimIndent()
        )
    }
}
