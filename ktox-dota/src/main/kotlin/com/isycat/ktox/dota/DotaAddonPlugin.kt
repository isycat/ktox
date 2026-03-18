package com.isycat.ktox.dota

import com.isycat.ktox.lua.KotlinToLuaExtension
import com.isycat.ktox.panorama.KtoxPanoramaExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Sync

/**
 * Root orchestration Gradle plugin for multi-project Dota 2 addon builds.
 *
 * Apply this plugin **only to the root project** of a multi-project Dota addon build.
 * It configures `:lua` and `:panorama` child projects to output into a local staged
 * build directory and provides sync tasks that mirror that staged output into real
 * Dota addon directories.
 *
 * Plugin id: `com.isycat.ktox-dota`
 *
 * ## Staged layout
 * ```
 * <root>/build/ktox-dota/
 *   content/
 *   scripts/vscripts/
 * ```
 *
 * ## Minimal usage
 * ```kotlin
 * plugins { id("com.isycat.ktox-dota") }
 * dotaAddon { }
 * ```
 */
class DotaAddonPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        require(project == project.rootProject) {
            "com.isycat.ktox-dota must be applied to the root project"
        }

        project.pluginManager.apply("base")

        val ext = project.extensions.create("dotaAddon", DotaAddonExtension::class.java)

        // projectName defaults to the project name; other defaults are set in DotaAddonExtension.init
        ext.projectName.convention(project.name)

        val stagedContentDir = project.layout.buildDirectory.dir("ktox-dota/content")
        val stagedVscriptsDir = project.layout.buildDirectory.dir("ktox-dota/scripts/vscripts")

        val effectiveContentDir: Provider<Directory> =
            ext.contentDir.orElse(
                project.layout.projectDirectory.dir("content-dir-not-configured")
            )

        val effectiveVscriptsDir: Provider<Directory> =
            ext.vscriptsDir.orElse(
                project.layout.projectDirectory.dir("vscripts-dir-not-configured")
            )

        val generateRootAddonLua = project.tasks.register(
            "generateRootAddonLua",
            GenerateRootAddonLuaTask::class.java
        ) { task ->
            task.onlyIf { ext.generateRootAddonLuaFile.get() && ext.luaEnabled.get() }
            task.outputFile.convention(
                stagedVscriptsDir.map { it.file("addon_game_mode.lua") }
            )
        }

        val buildAddon = project.tasks.register("buildAddon") { task ->
            task.group = "build"

            if (ext.luaEnabled.get()) {
                val luaProject = project.project(ext.luaProjectPath.get())
                task.dependsOn(luaProject.tasks.named("build"))
                task.dependsOn(generateRootAddonLua)
            }

            if (ext.panoramaEnabled.get()) {
                val panoProject = project.project(ext.panoramaProjectPath.get())
                task.dependsOn(panoProject.tasks.named("build"))
            }
        }

        val syncLua = project.tasks.register("syncLuaToDota", Sync::class.java) { task ->
            task.from(stagedVscriptsDir)
            task.into(effectiveVscriptsDir)
        }

        val syncPanorama = project.tasks.register("syncPanoramaToDota", Sync::class.java) { task ->
            task.from(stagedContentDir)
            task.into(effectiveContentDir)
        }

        project.tasks.register("syncAddon") { task ->
            task.group = "build"

            task.dependsOn(buildAddon)

            if (ext.luaEnabled.get()) task.dependsOn(syncLua)
            if (ext.panoramaEnabled.get()) task.dependsOn(syncPanorama)
        }

        project.tasks.named("build") { task ->
            task.dependsOn(buildAddon)
        }

        // afterEvaluate ensures the user's dotaAddon { } block has already run, so
        // luaEnabled / panoramaEnabled / luaProjectPath / panoramaProjectPath reflect
        // the final configured values rather than the defaults.
        project.afterEvaluate {
            configureLua(project, ext, stagedVscriptsDir)
            configurePanorama(project, ext, stagedContentDir)
        }
    }

    private fun configureLua(
        root: Project,
        ext: DotaAddonExtension,
        stagedVscriptsDir: Provider<Directory>
    ) {
        if (!ext.luaEnabled.get()) return

        val luaProject = root.project(ext.luaProjectPath.get())

        luaProject.pluginManager.apply("com.isycat.ktox-lua")

        val luaExt = luaProject.extensions.getByType(KotlinToLuaExtension::class.java)
        luaExt.outputDirectory.convention(stagedVscriptsDir)
    }

    private fun configurePanorama(
        root: Project,
        ext: DotaAddonExtension,
        stagedContentDir: Provider<Directory>
    ) {
        if (!ext.panoramaEnabled.get()) return

        val panoProject = root.project(ext.panoramaProjectPath.get())

        panoProject.pluginManager.apply("com.isycat.ktox-panorama")

        val panoExt = panoProject.extensions.getByType(KtoxPanoramaExtension::class.java)
        panoExt.outputDirectory.convention(stagedContentDir)
    }
}
