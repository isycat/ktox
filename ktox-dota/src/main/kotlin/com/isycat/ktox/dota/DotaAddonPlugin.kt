package com.isycat.ktox.dota

import com.isycat.dotahalp.steamutils.SteamLibraryLocator
import com.isycat.dotahalp.steamutils.dir
import com.isycat.ktox.dota.Constants.LUA_ENABLED_DEFAULT
import com.isycat.ktox.dota.Constants.PANORAMA_ENABLED_DEFAULT
import com.isycat.ktox.js.targets.v8.KotlinToV8JsExtension
import com.isycat.ktox.lua.KotlinToLuaExtension
import com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask
import com.isycat.ktox.panorama.KtoxPanoramaExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskProvider
import java.io.File

/**
 * Root orchestration Gradle plugin for multi-project Dota 2 addon builds.
 *
 * Apply this plugin **only to the root project** of a multi-project Dota addon build.
 * It configures `:lua` and `:panorama` child projects and provides sync tasks that mirror
 * output into real Dota addon directories.
 *
 * Plugin id: `com.isycat.ktox-dota`
 *
 * ## Content directory layout
 * The **root project** owns a `content/` directory that is the single source of truth for
 * all addon content. Static assets (images, materials, models, etc.) are committed. Generated
 * outputs from the panorama build are written into gitignored sub-paths:
 *
 * ```
 * <root>/content/
 *   panorama/
 *     .gitignore              ← ignores scripts/, layout/, styles/
 *     images/                 ← committed static assets
 *     scripts/custom_game/    ← generated JS (gitignored)
 *     layout/                 ← copied layout XML (gitignored)
 *     styles/                 ← copied CSS/Sass output (gitignored)
 *   materials/                ← committed
 *   models/                   ← committed
 *   …
 * ```
 *
 * ## Sync layout
 * - `syncLuaToDota`             : `<build>/ktox-dota/scripts/vscripts/` → `game/dota_addons/<name>/scripts/vscripts/` (Sync)
 * - `syncContentToDota`         : `<root>/content/`                     → `content/dota_addons/<name>/`              (Sync)
 * - `syncAddonIncremental`      : incremental transpile (only changed files) + sync — fast alternative to `syncAddon`
 * - `syncLuaToDotaIncremental`  : incremental Lua transpile + sync to vscripts dir
 * - `syncContentToDotaIncremental`: incremental Panorama/JS transpile + sync to content dir
 * - `dev`                        : blocking watch task — full initial transpile + sync, then re-transpiles and
 *                                   syncs only changed files on each save; Lua and Panorama run on separate threads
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

        ext.luaEnabled.convention(LUA_ENABLED_DEFAULT)
        ext.panoramaEnabled.convention(PANORAMA_ENABLED_DEFAULT)

        // projectName defaults to the project name; other defaults are set in DotaAddonExtension.init
        ext.projectName.convention(project.name)

        // addonContentDir defaults to <rootProject>/content/ — the single source of truth for
        // all addon content (committed static assets + gitignored generated panorama outputs).
        ext.addonContentDir.convention(project.layout.projectDirectory.dir("content"))

        val stagedVscriptsDir = project.layout.buildDirectory.dir("ktox-dota/scripts/vscripts")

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

        // syncLuaToDota: Sync so deleted Lua files are removed from the live addon dir.
        val syncLua =
            project.tasks.register("syncLuaToDota", Sync::class.java) { task ->
                task.from(stagedVscriptsDir)
                task.into(effectiveVscriptsDir)
                task.dependsOn(buildAddon)
            }

        // syncContentToDota: Sync the root project's content/ dir to the live Dota addon
        // content directory.  The root project OWNS the entire addon content tree, so Sync
        // (which removes stale destination files) is correct and gives accurate results.
        // Generated sub-paths (panorama/scripts, layout, styles) are populated by the
        // panorama build before this task runs.
        val syncContent =
            project.tasks.register("syncContentToDota", Sync::class.java) { task ->
                task.from(ext.addonContentDir)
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
            configurePanorama(project, ext)
            configureSyncAddonIncremental(
                project,
                ext,
                stagedVscriptsDir,
                generateRootAddonLua,
                effectiveVscriptsDir,
                effectiveContentDir,
            )
        }

        // dev is registered lazily so its configuration action runs only when the
        // task is actually in the execution graph — by that time every project (including
        // child projects) has been fully evaluated and their extensions are available.
        project.tasks.register("dev", DevAddonTask::class.java) { task ->
            task.group = "build"
            task.description =
                "Watches Lua and Panorama source files and re-transpiles + syncs on every " +
                "change without restarting Gradle."

            task.luaEnabled.convention(ext.luaEnabled)
            task.panoramaEnabled.convention(ext.panoramaEnabled)
            task.detailedPerformanceLogging.convention(ext.detailedPerformanceLogging)

            if (ext.luaEnabled.get()) {
                val luaProject = project.project(ext.luaProjectPath.get())
                luaProject.extensions
                    .findByType(SourceSetContainer::class.java)
                    ?.findByName("main")
                    ?.let { mainSS ->
                        task.luaSourceDirectories.from(mainSS.allSource.srcDirs)
                    }
                // Wire the compile classpath directly from the named configuration so that
                // the @get:Classpath annotation causes Gradle to resolve it on the task
                // execution thread (which holds the exclusive resolution lock) before the
                // task action runs.
                task.luaCompileClasspath.from(
                    luaProject.configurations.named("compileClasspath"),
                )
                luaProject.extensions
                    .findByType(KotlinToLuaExtension::class.java)
                    ?.let { luaExt ->
                        task.luaOutputDirectory.convention(luaExt.outputDirectory)
                        task.luaRootNamespace.convention(luaExt.rootNamespace)
                        task.luaSkipRequirePackages.convention(luaExt.skipRequirePackages)
                        task.luaCopyKtoxLib.convention(luaExt.copyKtoxLib)
                    }
                task.luaSyncDir.convention(effectiveVscriptsDir)
            }

            if (ext.panoramaEnabled.get()) {
                val panoProject = project.project(ext.panoramaProjectPath.get())
                panoProject.extensions
                    .findByType(SourceSetContainer::class.java)
                    ?.findByName("main")
                    ?.let { mainSS ->
                        task.panoramaSourceDirectories.from(mainSS.allSource.srcDirs)
                        task.panoramaCompileClasspath.from(mainSS.output.classesDirs)
                    }
                // Same rationale as luaCompileClasspath above.
                task.panoramaCompileClasspath.from(
                    panoProject.configurations.named("compileClasspath"),
                )
                panoProject.extensions
                    .findByType(KtoxPanoramaExtension::class.java)
                    ?.let { panoExt ->
                        task.panoramaOutputDirectory.convention(panoExt.outputDirectory)
                        task.panoramaRootNamespace.convention(panoExt.rootNamespace)
                        task.panoramaLayoutSourceDir.convention(panoExt.layoutSourceDir)
                        task.panoramaLayoutOutputDir.convention(panoExt.layoutOutputDir)
                        task.panoramaStylesSourceDir.convention(panoExt.stylesSourceDir)
                        task.panoramaStylesOutputDir.convention(panoExt.stylesOutputDir)
                    }
                // Wire the DSL classpath so that .dota.xml.kts hot-path recompile uses
                // the correct URLClassLoader rather than the plugin's own classloader.
                task.panoramaDslClasspath.from(
                    panoProject.configurations.named("dotaXmlDslClasspath"),
                )
                // Wire the project's compiled class directories so that .dota.xml.kts
                // scripts can resolve imported helpers from the panorama project's
                // src/main/kotlin.  We also depend on compileDotaXmlKts (which depends on
                // compileKotlin) to ensure the class files exist before watching starts.
                panoProject.extensions
                    .findByType(SourceSetContainer::class.java)
                    ?.findByName("main")
                    ?.let { mainSS ->
                        task.panoramaScriptExtraClasspath.from(mainSS.output.classesDirs)
                    }
                task.dependsOn(panoProject.tasks.named("compileDotaXmlKts"))
                task.dependsOn(panoProject.tasks.named("copyPanoramaLayout"))
                task.dependsOn(panoProject.tasks.named("copyPanoramaStyles"))
                panoProject.extensions
                    .findByType(KotlinToV8JsExtension::class.java)
                    ?.let { v8Ext ->
                        task.panoramaSkipImportPackages.convention(v8Ext.skipImportPackages)
                    }
                task.addonContentDir.convention(ext.addonContentDir)
                task.contentSyncDir.convention(effectiveContentDir)
            }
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

        luaProject.pluginManager.apply("com.isycat.ktox.lua")

        // Make @Dota2Class (and other ktox-dota annotations) available on the Kotlin
        // compile classpath of the Lua sub-project so that user source files can import
        // and use @Dota2Class without a manual compileOnly dependency declaration.
        // We add the plugin's own JAR/classes directory because it is guaranteed to be on
        // the classpath regardless of whether the build is a composite or a published
        // plugin — no hardcoded Maven coordinates required.
        //
        // We also ensure that ktox annotation imports (e.g. @Dota2Class) never generate
        // Lua require() calls at transpile time, regardless of the user's skipRequirePackages
        // configuration. This must run in luaProject.afterEvaluate so it fires after the
        // user's build script has finished configuring skipRequirePackages.
        luaProject.afterEvaluate { lp ->
            lp.configurations.findByName("compileOnly")?.let { config ->
                val pluginLocation =
                    DotaAddonPlugin::class.java.protectionDomain.codeSource.location
                config.dependencies.add(
                    lp.dependencies.create(lp.files(pluginLocation)),
                )
            }
            if (ext.dotaLuaTypesVersion.isPresent) {
                lp.configurations.findByName("implementation")?.let { config ->
                    config.dependencies.add(
                        lp.dependencies.create(
                            "com.isycat.dota:lua-types:${ext.dotaLuaTypesVersion.get()}",
                        ),
                    )
                }
            }
            lp.tasks.withType(TranspileKotlinToLuaTask::class.java).configureEach { task ->
                // Use get()+set() instead of add() to correctly merge with the convention value.
                // Gradle's SetProperty.add() silently discards the convention when any explicit
                // element is added, which would cause user-configured skipRequirePackages entries
                // (e.g. "com.isycat.dota.lua") to be lost. Resolving the current value eagerly
                // and re-setting preserves whatever the user (or the default convention) provided.
                val existing = task.skipRequirePackages.get()
                task.skipRequirePackages.set(existing + "com.isycat.ktox.")
            }
        }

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
    ) {
        if (!ext.panoramaEnabled.get()) return

        val panoProject = root.project(ext.panoramaProjectPath.get())

        panoProject.pluginManager.apply("com.isycat.ktox-panorama")

        panoProject.afterEvaluate { pp ->
            if (ext.dotaPanoramaTypesVersion.isPresent) {
                pp.configurations.findByName("implementation")?.let { config ->
                    config.dependencies.add(
                        pp.dependencies.create(
                            "com.isycat.dota:panorama-types:${ext.dotaPanoramaTypesVersion.get()}",
                        ),
                    )
                }
            }
        }

        val panoExt = panoProject.extensions.getByType(KtoxPanoramaExtension::class.java)

        // Direct all three panorama output types into the root project's content dir.
        // All three destination sub-paths are gitignored in content/panorama/.gitignore.
        // syncContentToDota then syncs the full content/ tree to the live Dota addon dir.
        panoExt.outputDirectory.convention(
            ext.addonContentDir.map { it.dir("panorama/scripts/custom_game") },
        )
        panoExt.layoutOutputDir.convention(
            ext.addonContentDir.map { it.dir("panorama/layout/custom_game") },
        )
        panoExt.stylesOutputDir.convention(
            ext.addonContentDir.map { it.dir("panorama/styles/custom_game") },
        )
    }

    private fun configureSyncAddonIncremental(
        root: Project,
        ext: DotaAddonExtension,
        stagedVscriptsDir: Provider<Directory>,
        generateRootAddonLua: TaskProvider<GenerateRootAddonLuaTask>,
        effectiveVscriptsDir: Provider<Directory>,
        effectiveContentDir: Provider<Directory>,
    ) {
        // syncLuaToDotaIncremental: Sync staged vscripts (output of incremental Lua
        // transpile) into the live Dota addon vscripts directory.
        val syncLuaIncremental =
            root.tasks.register("syncLuaToDotaIncremental", Sync::class.java) { task ->
                task.from(stagedVscriptsDir)
                task.into(effectiveVscriptsDir)
                if (ext.luaEnabled.get()) {
                    val luaProject = root.project(ext.luaProjectPath.get())
                    task.dependsOn(luaProject.tasks.named("transpileKotlinToLua"))
                    task.dependsOn(generateRootAddonLua)
                }
            }

        // syncContentToDotaIncremental: Sync the root project's content/ dir (including
        // panorama outputs already written there by transpileKotlinToV8Js and layout/style
        // copy tasks) into the live Dota addon content directory.
        val syncContentIncremental =
            root.tasks.register("syncContentToDotaIncremental", Sync::class.java) { task ->
                task.from(ext.addonContentDir)
                task.into(effectiveContentDir)
                if (ext.panoramaEnabled.get()) {
                    val panoProject = root.project(ext.panoramaProjectPath.get())
                    task.dependsOn(panoProject.tasks.named("transpileKotlinToV8Js"))
                    task.dependsOn(panoProject.tasks.named("copyPanoramaLayout"))
                    task.dependsOn(panoProject.tasks.named("compileDotaXmlKts"))
                    task.dependsOn(panoProject.tasks.named("copyPanoramaStyles"))
                }
            }

        root.tasks.register("syncAddonIncremental") { task ->
            task.group = "build"
            task.description =
                "Incrementally transpile only changed Kotlin files (with full context) and " +
                "sync the outputs to the live Dota addon directories."
            if (ext.luaEnabled.get()) task.dependsOn(syncLuaIncremental)
            if (ext.panoramaEnabled.get()) task.dependsOn(syncContentIncremental)
        }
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
