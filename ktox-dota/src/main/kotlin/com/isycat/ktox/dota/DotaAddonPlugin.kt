package com.isycat.ktox.dota

import com.isycat.dotahalp.steamutils.SteamLibraryLocator
import com.isycat.dotahalp.steamutils.dir
import com.isycat.ktox.lua.KotlinToLuaExtension
import com.isycat.ktox.panorama.KtoxPanoramaExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskProvider
import java.io.File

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
 *   scripts/vscripts/          ← transpiled Lua + generated addon_game_mode.lua
 *   content/
 *     panorama/
 *       scripts/
 *         custom_game/         ← transpiled Panorama JS
 * ```
 *
 * ## Sync layout
 * - `syncLuaToDota`     : staged `scripts/vscripts/`         → `game/dota_addons/<name>/scripts/vscripts/` (Sync)
 * - `syncContentToDota` : project `staticContentDir` + staged JS → `content/dota_addons/<name>/` (Copy)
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

        // staticContentDir defaults to <rootProject>/content/
        ext.staticContentDir.convention(project.layout.projectDirectory.dir("content"))

        // Staging directories inside the build dir.
        // JS goes into the Dota-conventional panorama/scripts/custom_game/ sub-path so that
        // it doesn't collide with images, layouts, styles, etc. when copied to the live addon.
        val stagedVscriptsDir = project.layout.buildDirectory.dir("ktox-dota/scripts/vscripts")
        val stagedContentDir = project.layout.buildDirectory.dir("ktox-dota/content")
        val stagedJsDir = project.layout.buildDirectory.dir("ktox-dota/content/panorama/scripts/custom_game")

        val generateRootAddonLua =
            project.tasks.register(
                "generateRootAddonLua",
                GenerateRootAddonLuaTask::class.java,
            ) { task ->
                task.onlyIf { ext.generateRootAddonLuaFile.get() && ext.luaEnabled.get() }
                task.outputFile.convention(
                    stagedVscriptsDir.map { it.file("addon_game_mode.lua") },
                )
                // luaEntryPoint is wired lazily in afterEvaluate via configureLua
            }

        val buildAddon =
            project.tasks.register("buildAddon") { task ->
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

        val steamLibrary = SteamLibraryLocator.forAppId("570")

        fun steamPath(path: (addonName: String) -> String): File? =
            steamLibrary?.dir(path(ext.projectName.get()))
                ?: throw IllegalStateException("Steam library not found")
        val dotaContentDirProvider =
            project.provider {
                steamPath { addon -> "steamapps/common/dota 2 beta/content/dota_addons/$addon" }
            }
        val dotaScriptsDirProvider =
            project.provider {
                steamPath { addon -> "steamapps/common/dota 2 beta/game/dota_addons/$addon/scripts/vscripts" }
            }

        val effectiveContentDir: Provider<Directory> =
            ext.contentDir.orElse(project.layout.dir(dotaContentDirProvider))

        val effectiveVscriptsDir: Provider<Directory> =
            ext.vscriptsDir.orElse(project.layout.dir(dotaScriptsDirProvider))

        // syncLuaToDota uses Sync so that deleted Lua files are removed from the live addon dir.
        val syncLua =
            project.tasks.register("syncLuaToDota", Sync::class.java) { task ->
                task.from(stagedVscriptsDir)
                task.into(effectiveVscriptsDir)
                task.dependsOn(buildAddon)
            }

        // syncContentToDota uses Copy (not Sync) so that it does NOT delete images, layouts,
        // styles, models, materials, etc. that live in the Dota content dir but were not
        // generated by this build. Two sources are merged into the live addon content dir:
        //   1. stagedContentDir — generated panorama JS under panorama/scripts/custom_game/
        //   2. staticContentDir — project-owned static content (if the dir exists)
        val syncContent =
            project.tasks.register("syncContentToDota", Copy::class.java) { task ->
                task.from(stagedContentDir)
                task.from(ext.staticContentDir)
                task.into(effectiveContentDir)
                task.dependsOn(buildAddon)
            }

        project.tasks.register("syncAddon") { task ->
            task.group = "build"

            task.dependsOn(buildAddon)

            if (ext.luaEnabled.get()) task.dependsOn(syncLua)
            if (ext.panoramaEnabled.get()) task.dependsOn(syncContent)
        }

        project.tasks.named("build") { task ->
            task.dependsOn(buildAddon)
        }

        // afterEvaluate fires after the root project's build script, which means dotaAddon { }
        // has run and ext.luaEnabled / ext.generateRootAddonLuaFile reflect user-set values.
        // NOTE: child project build scripts have NOT yet run here, so we only perform SET
        // operations (apply plugin, set lazy conventions) rather than reading child extension values.
        project.afterEvaluate {
            configureLua(project, ext, stagedVscriptsDir, generateRootAddonLua)
            configurePanorama(project, ext, stagedJsDir)
        }

        // projectsEvaluated fires after ALL projects (including child projects) have been
        // configured, so child extension values (e.g. kotlinToLua.luaEntryPoint) are final.
        // Use this hook for eager validation only.
        project.gradle.projectsEvaluated {
            validateAddonConfig(project, ext)
        }
    }

    private fun configureLua(
        root: Project,
        ext: DotaAddonExtension,
        stagedVscriptsDir: Provider<Directory>,
        generateRootAddonLua: TaskProvider<GenerateRootAddonLuaTask>,
    ) {
        if (!ext.luaEnabled.get()) return

        val luaProject = root.project(ext.luaProjectPath.get())

        luaProject.pluginManager.apply("com.isycat.ktox-lua")

        val luaExt = luaProject.extensions.getByType(KotlinToLuaExtension::class.java)
        luaExt.outputDirectory.convention(stagedVscriptsDir)

        if (ext.generateRootAddonLuaFile.get()) {
            // Wire luaEntryPoint lazily — the Provider chain resolves at task execution time,
            // after the child project's build script has set the actual value.
            generateRootAddonLua.configure { task ->
                task.luaEntryPoint.convention(luaExt.luaEntryPoint)
            }
        }
    }

    private fun configurePanorama(
        root: Project,
        ext: DotaAddonExtension,
        stagedJsDir: Provider<Directory>,
    ) {
        if (!ext.panoramaEnabled.get()) return

        val panoProject = root.project(ext.panoramaProjectPath.get())

        panoProject.pluginManager.apply("com.isycat.ktox-panorama")

        val panoExt = panoProject.extensions.getByType(KtoxPanoramaExtension::class.java)
        // Output goes directly into the Dota-conventional panorama/scripts/custom_game/ location
        // inside the staged content dir, NOT the content root, so it never collides with images etc.
        panoExt.outputDirectory.convention(stagedJsDir)
    }

    private fun validateAddonConfig(
        root: Project,
        ext: DotaAddonExtension,
    ) {
        if (!ext.luaEnabled.get() || !ext.generateRootAddonLuaFile.get()) return

        val luaProject = root.project(ext.luaProjectPath.get())
        val luaExt = luaProject.extensions.getByType(KotlinToLuaExtension::class.java)

        // Validate: luaEntryPoint must be configured when generateRootAddonLuaFile = true.
        val entryPoint = luaExt.luaEntryPoint.getOrElse("")
        if (entryPoint.isBlank()) {
            error(
                "dotaAddon.generateRootAddonLuaFile = true requires " +
                    "kotlinToLua.luaEntryPoint to be configured in project '${luaProject.path}'. " +
                    "Either set luaEntryPoint or set generateRootAddonLuaFile = false.",
            )
        }

        // Validate: if addon_game_mode.kt exists in the source tree, the transpiler will
        // already produce addon_game_mode.lua, which would conflict with the generated file.
        val sourceSets = luaProject.extensions.findByType(SourceSetContainer::class.java)
        val hasConflict =
            sourceSets
                ?.findByName("main")
                ?.allSource
                ?.files
                ?.any { it.name == "addon_game_mode.kt" }
                ?: false
        if (hasConflict) {
            error(
                "addon_game_mode.kt exists in project '${luaProject.path}' sources but " +
                    "dotaAddon.generateRootAddonLuaFile = true. " +
                    "Set generateRootAddonLuaFile = false to use the transpiled file instead.",
            )
        }
    }
}
