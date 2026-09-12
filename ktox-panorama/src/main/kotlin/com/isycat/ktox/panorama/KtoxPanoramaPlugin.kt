package com.isycat.ktox.panorama

import com.isycat.ktox.core.gradle.KtoxExtension
import com.isycat.ktox.js.gradle.TranspileKotlinToJsTask
import com.isycat.ktox.js.targets.v8.KotlinToV8JsExtension
import io.freefair.gradle.plugins.sass.SassCompile
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.Sync

/**
 * Gradle plugin that adds Kotlin-to-Panorama JS transpilation support for Dota 2 addon UI.
 *
 * Wraps [com.isycat.ktox.js.targets.v8.V8JsPlugin] and exposes a dedicated
 * [KtoxPanoramaExtension] DSL.
 *
 * ## Source layout
 * Source files live inside the panorama sub-project. The `/custom_game` sub-path is
 * appended automatically on the output side — sources do not replicate it:
 *
 * ```
 * src/main/
 *   kotlin/           ← Kotlin source transpiled to JS scripts/custom_game/
 *   layout/           ← Panorama XML layout files  → layout/custom_game/
 *   styles/           ← Panorama CSS/Sass files    → styles/custom_game/
 * ```
 *
 * ## Output layout (default when used via [com.isycat.ktox.dota.DotaAddonPlugin])
 * All three output types are written into the root project's `content/` tree and gitignored:
 *
 * ```
 * <root>/content/panorama/
 *   scripts/custom_game/  ← transpiled JS
 *   layout/custom_game/   ← copied layout XML
 *   styles/custom_game/   ← copied CSS/Sass output
 * ```
 *
 * Plugin id: `com.isycat.ktox-panorama`
 */
class KtoxPanoramaPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val dslVersion = project.findProperty("dotaPanoramaTypesVersion") as? String ?: "0.0.16"

        project.pluginManager.apply("com.isycat.ktox.js.v8")

        val ext = project.extensions.create("ktoxPanorama", KtoxPanoramaExtension::class.java)

        // Panorama is a *consuming* project (not a library), so the runtime helper libs
        // (e.g. ktox_sequence.js) must be copied to the output directory when needed.
        // Also, Panorama uses $.Msg for both println and print (there is no console.log or stdout),
        // and Panorama's V8 does not support ES2020+ optional chaining syntax.
        project.tasks.withType(TranspileKotlinToJsTask::class.java).configureEach { task ->
            task.copyKtoxLib.convention(true)
            task.additionalCompanionLibs.add("ktox_panorama")
            task.printlnFunctionName.convention("$.Msg")
            task.printFunctionName.convention("$.Msg")
            task.useOptionalChaining.convention(false)
        }

        ext.outputDirectory.convention(
            project.layout.buildDirectory.dir("generated/panorama/scripts/custom_game"),
        )
        ext.layoutSourceDir.convention(project.layout.projectDirectory.dir("src/main/layout"))
        ext.stylesSourceDir.convention(project.layout.projectDirectory.dir("src/main/styles"))
        ext.layoutOutputDir.convention(
            project.layout.buildDirectory.dir("generated/panorama/layout/custom_game"),
        )
        ext.stylesOutputDir.convention(
            project.layout.buildDirectory.dir("generated/panorama/styles/custom_game"),
        )

        // dotaXmlDslClasspath: resolvable configuration that provides XMLUtils and the
        // Kotlin Scripting runtime from com.isycat.ktox:dota-panorama-layout-dsl.
        // Resolved lazily — only when compileDotaXmlKts actually executes.
        val dslClasspathConfig =
            project.configurations.create("dotaXmlDslClasspath") {
                it.isCanBeResolved = true
                it.isCanBeConsumed = false
                // it.isVisible = false // Deprecated; does nothing
                it.description =
                    "Classpath for com.isycat.ktox:dota-panorama-layout-dsl used by compileDotaXmlKts."
            }
        project.dependencies.add(
            "dotaXmlDslClasspath",
            "com.isycat.ktox:dota-panorama-layout-dsl:$dslVersion",
        )

        // Also add the DSL library and its layout-kts base to compileOnly so that IntelliJ
        // can resolve DSL symbols and provide code completions inside *.dota.xml.kts files,
        // and so that helper .kt files in src/main/kotlin or src/main/layout can use DSL types
        // (Panel, Label, etc. inherit BasePanoramaScope from panorama-layout-kts).
        //
        // panorama-layout-kts is NOT pulled in at compile time through dota-panorama-layout-dsl
        // or panorama-types (both only expose it in the runtimeElements variant).
        project.plugins.withId("java") {
            project.dependencies.add("compileOnly", "com.isycat.ktox:dota-panorama-layout-dsl:$dslVersion")
            project.dependencies.add("compileOnly", "com.isycat.ktox:panorama-layout-kts:$dslVersion")
        }

        // Which staged layouts the renderer owns (see CompileDotaXmlKtsTask.producedLayoutsManifest).
        val producedLayoutsManifest = project.layout.buildDirectory.file("ktox-panorama/produced-layouts.txt")

        // compileDotaXmlKts: Evaluate *.dota.xml.kts DSL scripts and write the resulting
        // Panorama XML into layoutOutputDir alongside the plain .xml layout files.
        val compileDotaXmlKts =
            project.tasks.register("compileDotaXmlKts", CompileDotaXmlKtsTask::class.java) { task ->
                task.sourceDir.convention(ext.layoutSourceDir)
                task.outputDir.convention(ext.layoutOutputDir)
                task.producedLayoutsManifest.convention(producedLayoutsManifest)
                task.dslClasspath.from(dslClasspathConfig)
                task.onlyIf {
                    ext.layoutSourceDir
                        .get()
                        .asFile
                        .exists()
                }

                // ── Benchmark timing ──────────────────────────────────────────────────
                var startMs = 0L
                task.doFirst { startMs = System.currentTimeMillis() }
                task.doLast { t ->
                    t.logger.lifecycle(
                        "[ktox benchmark] compileDotaXmlKts: ${System.currentTimeMillis() - startMs}ms",
                    )
                }
            }

        // Wire compiled project classes to compileDotaXmlKts so that .dota.xml.kts scripts
        // can import helpers defined in src/main/kotlin and src/main/layout.
        project.plugins.withId("java") {
            val sourceSets = project.extensions.getByType(SourceSetContainer::class.java)
            val mainSourceSet = sourceSets.getByName("main")

            // Add layout/kotlin sources to the Kotlin compile source set so that helper .kt
            // files placed under src/main/layout/kotlin are compiled and available to scripts.
            // SourceDirectorySet is part of Gradle's core API (no KGP import needed), so this
            // approach is safe across KGP versions and in composite-build plugin classloaders.
            project.plugins.withId("org.jetbrains.kotlin.jvm") {
                val kotlinSrcDirs =
                    mainSourceSet.extensions.findByName("kotlin") as? SourceDirectorySet
                kotlinSrcDirs?.srcDir(ext.layoutSourceDir.map { it.dir("kotlin") })
            }

            compileDotaXmlKts.configure { task ->
                // Compiled classes from the project's main source set are needed so that
                // the Kotlin script compiler can resolve imported symbols. The full compile
                // classpath rides along because rendering CONSTRUCTS @PanoramaView classes
                // (layout capture runs their constructors, including field initializers), so
                // any project-dep class a view references must be loadable at render time.
                task.scriptExtraClasspath.from(mainSourceSet.output.classesDirs, mainSourceSet.compileClasspath)
                task.dependsOn("compileKotlin")
            }
        }

        // compileDotaXmlKts must always run AFTER copyPanoramaLayout — this is enforced
        // below (after copyLayout is registered) via mustRunAfter.

        // checkJsOutput scans the staged scripts tree that compileDotaXmlKts also writes into —
        // without an explicit ordering Gradle 9's implicit-dependency validation fails the build
        // when both run in one invocation.
        project.tasks.matching { it.name == "checkJsOutput" }.configureEach { task ->
            task.mustRunAfter(compileDotaXmlKts)
        }

        // Benchmark timing for transpileKotlinToV8Js (panorama JS transpilation).
        project.tasks.withType(TranspileKotlinToJsTask::class.java).configureEach { task ->
            var startMs = 0L
            task.doFirst { startMs = System.currentTimeMillis() }
            task.doLast { t ->
                t.logger.lifecycle(
                    "[ktox benchmark] transpileKotlinToV8Js: ${System.currentTimeMillis() - startMs}ms",
                )
            }
        }

        // copyPanoramaLayout: Sync layout source → layoutOutputDir.
        // Sync so that deleted source files are also removed from the destination.
        // .dota.xml.kts and .kt files are excluded — they are handled by compileDotaXmlKts.
        // Compiled XML files (produced by compileDotaXmlKts, recorded in its manifest) survive the
        // Sync; copies of deleted plain layouts do not. compileDotaXmlKts is ordered to run after
        // this task via mustRunAfter, ensuring compiled XMLs are always (re)generated after the Sync.
        val copyLayout =
            project.tasks.register("copyPanoramaLayout", Sync::class.java) { task ->
                task.from(ext.layoutSourceDir) { spec ->
                    spec.exclude("**/*.dota.xml.kts")
                    spec.exclude("**/*.kt")
                    spec.exclude("kotlin/**")
                }
                task.into(ext.layoutOutputDir)
                task.includeEmptyDirs = false
                task.preserve { p -> p.include("**/*.xml") }
                // Sync honours only string patterns in `preserve` (a Spec there is silently dropped), and
                // `**/*.xml` also kept a DELETED plain layout's copy forever. So the copies are pruned
                // against the record compileDotaXmlKts keeps: an xml that is neither copied from the
                // source nor one of its layouts goes. No record yet (a first build): nothing is removed.
                val manifestFile = producedLayoutsManifest.map { it.asFile }
                val layoutSource = ext.layoutSourceDir
                task.doLast("prune copies of deleted layouts") { t ->
                    val manifest = manifestFile.get()
                    if (!manifest.isFile) return@doLast
                    val owned = PanoramaLayoutRenderer.readProducedLayouts(manifest)
                    val copied = PanoramaLayoutRenderer.layoutAssetPaths(layoutSource.get().asFile)
                    val out = (t as Sync).destinationDir
                    out.walkTopDown().filter { it.isFile && it.extension == "xml" }.toList().forEach { file ->
                        val rel = file.relativeTo(out).invariantSeparatorsPath
                        if (rel !in copied && rel !in owned && file.delete()) t.logger.lifecycle("[ktox panorama] removed stale layout $rel")
                    }
                }
                task.onlyIf {
                    ext.layoutSourceDir
                        .get()
                        .asFile
                        .exists()
                }
            }

        // compilePanoramaSass: Compile .sass/.scss files from stylesSourceDir to an intermediate
        // directory using the io.freefair.sass-java plugin's SassCompile task type.
        project.pluginManager.apply("io.freefair.sass-java")
        val sassCompiledDir =
            project.layout.buildDirectory.dir("generated/panorama/sass-compiled/custom_game")
        val compileSass =
            project.tasks.register("compilePanoramaSass", SassCompile::class.java) { task ->
                task.source(ext.stylesSourceDir)
                task.include("**/*.sass", "**/*.scss")
                task.destinationDir.convention(sassCompiledDir)
                // Dota's Panorama CSS parser cannot consume source maps, so emitting them
                // only leaves a dangling `/*# sourceMappingURL */` comment and stray .map
                // files. Disable them outright.
                task.sourceMapEnabled.convention(false)
            }

        // copyPanoramaStyles: Sync plain CSS from stylesSourceDir and compiled CSS from
        // compilePanoramaSass into stylesOutputDir.
        val copyStyles =
            project.tasks.register("copyPanoramaStyles", Sync::class.java) { task ->
                // Copy plain CSS files (skip sass/scss — those are handled by compilePanoramaSass).
                task.from(ext.stylesSourceDir) { spec ->
                    spec.exclude("**/*.sass", "**/*.scss", "**/*.css.map")
                }
                // Include compiled CSS produced by compilePanoramaSass (skip source maps).
                task.from(compileSass.flatMap { it.destinationDir }) { spec ->
                    spec.exclude("**/*.css.map")
                }
                task.into(ext.stylesOutputDir)
                task.dependsOn(compileSass)
                task.onlyIf {
                    ext.stylesSourceDir
                        .get()
                        .asFile
                        .exists()
                }
            }

        // compileDotaXmlKts must always run AFTER copyPanoramaLayout so that the Sync task
        // cannot delete compiled XML outputs that were generated in a previous run.
        compileDotaXmlKts.configure { task -> task.mustRunAfter(copyLayout) }

        // First-class RAW .js sources (KTOX-ISSUES #3): plain JS under src/main/js deploys
        // verbatim into the staged scripts tree alongside the transpiled output — registered in
        // preserveOutputs so the transpiler's orphan sweep keeps it, and auto-included by the
        // injector like any other script.
        val rawJsDir = project.layout.projectDirectory.dir("src/main/js")
        project.tasks.withType(TranspileKotlinToJsTask::class.java).configureEach { task ->
            task.preserveOutputs.addAll(
                project.provider {
                    val base = rawJsDir.asFile
                    if (!base.isDirectory) {
                        emptySet()
                    } else {
                        base
                            .walkTopDown()
                            .filter { it.isFile && it.extension == "js" }
                            .map { it.relativeTo(base).invariantSeparatorsPath }
                            .toSet()
                    }
                },
            )
        }
        val copyRawJs =
            project.tasks.register("copyRawJs", org.gradle.api.tasks.Copy::class.java) { task ->
                task.group = "build"
                task.description = "Copies raw .js sources (src/main/js) into the staged scripts tree."
                task.from(rawJsDir) { it.include("**/*.js") }
                task.into(ext.outputDirectory)
                task.onlyIf { rawJsDir.asFile.isDirectory }
                // The transpiler owns (and sweeps) the same output tree — order after it.
                task.mustRunAfter(project.tasks.withType(TranspileKotlinToJsTask::class.java))
            }

        // A layout producer STAGES A FINISHED LAYOUT (KTOX-ISSUES #239). The <scripts> block used to
        // be written only by the downstream injectPanoramaScripts, so any task graph holding a
        // producer WITHOUT it staged a hud.xml with zero script includes — a HUD that loads and does
        // nothing, every onload an undefined global — and ktox-dota's syncContentToDotaIncremental
        // (which lists the producers, not the injector) then copied that into the live addon.
        //
        // Finishing belongs to the producer because layoutOutputDir is the producer's OWN output: a
        // task that leaves its output half-written is lying to Gradle about it, which is also why
        // rewriting these files from a later task kept both producers permanently out of date.
        // Ordering cannot substitute. A finalizer is ordered only against the task it finalizes, so
        // under org.gradle.parallel (pocket2 sets it) a consumer that depends on the producer runs
        // BEFORE the finalizer — measured on Gradle 9.4 — and a rewrite racing the consumer's own
        // copy of those files is worse than a late one.
        val transpileTasks = project.tasks.withType(TranspileKotlinToJsTask::class.java)
        val stagedScripts = project.files(ext.outputDirectory)
        // The two directory PROVIDERS, not `ext` itself: the task action below is serialized into the
        // configuration cache, and it must carry only the paths it reads — not the whole extension.
        val layoutRoot = ext.layoutOutputDir
        val scriptsRoot = ext.outputDirectory
        fun Task.finishStagedLayouts() {
            // The script set is only complete once the transpile and the raw-.js staging have
            // written it; without these the producer would finish a layout against a STALE set —
            // the same wrong file, quieter.
            dependsOn(transpileTasks, copyRawJs)
            // Fingerprinted: the include list is part of what the producer emits, so a producer
            // whose own sources did not change must still re-stage when the script set changes.
            inputs
                .files(stagedScripts)
                .withPropertyName("panoramaScripts")
                .withPathSensitivity(PathSensitivity.RELATIVE)
            doLast("stage the <scripts> block") {
                PanoramaScriptInjector.injectAll(
                    layoutRoot = layoutRoot.get().asFile,
                    scriptsRoot = scriptsRoot.get().asFile,
                )
            }
        }
        copyLayout.configure { it.finishStagedLayouts() }
        compileDotaXmlKts.configure { it.finishStagedLayouts() }

        // injectPanoramaScripts: auto-register the <scripts> block of every layout XML to include
        // all transpiled JS. Runs after the layouts are in place (copy + compile) and after the JS
        // is transpiled, rewriting layoutOutputDir in place. Layout authors never hand-list scripts.
        // Kept as the tree-wide pass `assemble` and a manual invocation can name; with the producers
        // finishing their own output it rewrites nothing.
        val injectScripts =
            project.tasks.register("injectPanoramaScripts", InjectPanoramaScriptsTask::class.java) { task ->
                task.scriptsDir.convention(ext.outputDirectory)
                task.layoutDir.convention(ext.layoutOutputDir)
                task.dependsOn(copyLayout, compileDotaXmlKts)
                task.mustRunAfter(copyLayout, compileDotaXmlKts)
                // Depend on the JS transpile so the script set is complete when we enumerate it.
                task.dependsOn(project.tasks.withType(TranspileKotlinToJsTask::class.java))
                task.mustRunAfter(project.tasks.withType(TranspileKotlinToJsTask::class.java))
                // Raw .js must be staged before the script set is enumerated (KTOX-ISSUES #3).
                task.dependsOn(copyRawJs)
                task.mustRunAfter(copyRawJs)
                task.onlyIf {
                    ext.layoutOutputDir
                        .get()
                        .asFile
                        .exists()
                }
            }

        // Wire copy/compile tasks into the assemble lifecycle task.
        // Use plugins.withId("base") so the wiring is deferred until `base` is applied —
        // this avoids "task not found" errors when the plugin is applied cross-project
        // before the target project's own build script has run.
        project.plugins.withId("base") {
            project.tasks.named("assemble") { task ->
                task.dependsOn(copyLayout, copyStyles, compileDotaXmlKts, injectScripts)
            }
        }

        project.afterEvaluate {
            val v8Ext = project.extensions.getByType(KotlinToV8JsExtension::class.java)
            v8Ext.outputDirectory.convention(ext.outputDirectory)
            v8Ext.rootNamespace.convention(ext.rootNamespace)
        }
    }
}

/** Extension DSL exposed as `ktoxPanorama { }` in the consumer build script. */
abstract class KtoxPanoramaExtension : KtoxExtension() {
    /**
     * Source directory for Panorama XML layout files.
     * Defaults to `src/main/layout` in the panorama project directory.
     *
     * Files here are copied verbatim into [layoutOutputDir] (which appends `/custom_game`).
     * Do not include a `custom_game` sub-directory in source — the plugin adds it.
     */
    abstract val layoutSourceDir: DirectoryProperty

    /**
     * Destination directory for Panorama layout files.
     * Defaults to `<buildDir>/generated/panorama/layout/custom_game`.
     *
     * When consumed via DotaAddonPlugin, this is automatically
     * redirected to `<rootProject>/content/panorama/layout/custom_game/`.
     */
    abstract val layoutOutputDir: DirectoryProperty

    /**
     * Source directory for Panorama CSS/Sass style files.
     * Defaults to `src/main/styles` in the panorama project directory.
     *
     * Files here are copied verbatim into [stylesOutputDir] (which appends `/custom_game`).
     * Do not include a `custom_game` sub-directory in source — the plugin adds it.
     */
    abstract val stylesSourceDir: DirectoryProperty

    /**
     * Destination directory for Panorama style files.
     * Defaults to `<buildDir>/generated/panorama/styles/custom_game`.
     *
     * When consumed via DotaAddonPlugin, this is automatically
     * redirected to `<rootProject>/content/panorama/styles/custom_game/`.
     */
    abstract val stylesOutputDir: DirectoryProperty
}
