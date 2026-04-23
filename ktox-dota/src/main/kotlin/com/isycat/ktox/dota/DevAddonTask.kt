package com.isycat.ktox.dota

import com.isycat.ktox.dota.Constants.DETAILED_PERFORMANCE_LOGGING_DEFAULT
import com.isycat.ktox.dota.Constants.LUA_ENABLED_DEFAULT
import com.isycat.ktox.dota.Constants.PANORAMA_ENABLED_DEFAULT
import com.isycat.ktox.dota.DevAddonTask.Companion.DEBOUNCE_MS
import com.isycat.ktox.js.KotlinToJsWatchSession
import com.isycat.ktox.lua.KotlinToLuaWatchSession
import com.isycat.ktox.panorama.CompileDotaXmlKtsTask
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_DELETE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.StandardWatchEventKinds.OVERFLOW
import java.nio.file.WatchKey
import java.util.concurrent.TimeUnit

/**
 * Gradle task that provides a live dev build for Dota addon projects.
 *
 * ## How it works
 *
 * On first execution the task performs a full transpile of both the Lua and the
 * Panorama/JS source trees **in parallel** (each on its own daemon thread), syncs
 * the outputs to the live Dota addon directories, then watches both source trees
 * continuously for changes and blocks until the process is interrupted (Ctrl-C).
 *
 * ## Why it is fast
 *
 * - The [KotlinToLuaWatchSession] / [KotlinToJsWatchSession] maintain an in-memory
 *   cache of every parsed [org.jetbrains.kotlin.psi.KtFile].  When a file changes
 *   **only that one file is re-parsed from disk**; all other PSI trees are reused.
 * - The symbol index is rebuilt entirely from the PSI cache — **zero disk I/O** for
 *   unchanged files.
 * - A **50 ms debounce** window is applied to every batch of file-system events so
 *   that rapid IDE saves (format-on-save, multi-file operations, etc.) are coalesced
 *   into a single transpile pass.
 * - Lua and Panorama watchers run on **dedicated daemon threads** and never block
 *   each other — the two languages transpile concurrently.
 * - The Gradle JVM and the Kotlin PSI environment stay **alive between recompiles**;
 *   there is zero Gradle startup or classpath-loading overhead per change.
 *
 * Task id: `dev`
 */
@DisableCachingByDefault(because = "dev is a blocking watch task — it must never be cached or skipped")
abstract class DevAddonTask : DefaultTask() {
    init {
        // A watch task must always execute — it should never be considered up-to-date.
        outputs.upToDateWhen { false }
    }

    // ── Lua configuration ──────────────────────────────────────────────────

    /** When `false`, Lua watching/transpilation is skipped. */
    @get:Internal
    abstract val luaEnabled: Property<Boolean>

    @get:Internal
    abstract val luaSourceDirectories: ConfigurableFileCollection

    /**
     * Compile classpath for the Lua sub-project.  Declared as `@Classpath` so that
     * Gradle resolves the underlying configuration during input fingerprinting (on the
     * Gradle execution thread, which holds the exclusive resolution lock) before this
     * task's action runs.  The task action can then safely read `.files` from any thread.
     */
    @get:Classpath
    abstract val luaCompileClasspath: ConfigurableFileCollection

    @get:Internal
    abstract val luaOutputDirectory: DirectoryProperty

    @get:Internal
    abstract val luaRootNamespace: Property<String>

    @get:Internal
    abstract val luaSkipRequirePackages: SetProperty<String>

    @get:Internal
    abstract val luaCopyKtoxLib: Property<Boolean>

    /**
     * Live Dota vscripts directory (`game/dota_addons/<name>/scripts/vscripts/`).
     * When present, Lua outputs are mirrored here after every initial build and hot-path
     * transpile so the running game sees changes immediately.
     */
    @get:Internal
    abstract val luaSyncDir: DirectoryProperty

    // ── Panorama / JS configuration ────────────────────────────────────────

    /** When `false`, Panorama/JS watching/transpilation is skipped. */
    @get:Internal
    abstract val panoramaEnabled: Property<Boolean>

    @get:Internal
    abstract val panoramaSourceDirectories: ConfigurableFileCollection

    /**
     * Compile classpath for the Panorama sub-project.  See [luaCompileClasspath] for
     * the rationale behind the `@Classpath` annotation.
     */
    @get:Classpath
    abstract val panoramaCompileClasspath: ConfigurableFileCollection

    @get:Internal
    abstract val panoramaOutputDirectory: DirectoryProperty

    @get:Internal
    abstract val panoramaRootNamespace: Property<String>

    @get:Internal
    abstract val panoramaSkipImportPackages: SetProperty<String>

    /**
     * Source directory for Panorama layout files (plain `.xml` and `.dota.xml.kts`).
     * When present, the watcher also monitors this directory and re-runs
     * `compileDotaXmlKts` on changes to `.dota.xml.kts` files.
     */
    @get:Internal
    abstract val panoramaLayoutSourceDir: DirectoryProperty

    /**
     * Destination directory for compiled Panorama layout XML.
     * Used to locate the compiled `.xml` when mirroring a changed `.dota.xml.kts` file
     * into [contentSyncDir].
     */
    @get:Internal
    abstract val panoramaLayoutOutputDir: DirectoryProperty

    /**
     * Classpath of `com.isycat.ktox:dota-panorama-layout-dsl` (and its transitive deps).
     * Resolved from the `dotaXmlDslClasspath` configuration of the panorama sub-project.
     * Declared as `@Classpath` so Gradle resolves it during input fingerprinting (on the
     * Gradle execution thread) before this task's action runs — allowing the action to
     * safely read `.files` from its daemon watcher thread.
     */
    @get:Classpath
    abstract val panoramaDslClasspath: ConfigurableFileCollection

    /**
     * Compiled class output directories for the panorama sub-project (output of
     * `compileKotlin`).  Added to the URLClassLoader used by the `.dota.xml.kts` script
     * compiler so that scripts can import helpers defined in `src/main/kotlin`.
     *
     * Declared as `@Classpath` so Gradle resolves the underlying file collection on the
     * task execution thread before the daemon watcher threads start.
     */
    @get:Classpath
    abstract val panoramaScriptExtraClasspath: ConfigurableFileCollection

    /**
     * Source directory for Panorama CSS/Sass style files.
     * When present, the watcher also monitors this directory and copies/compiles
     * changed style files directly to [panoramaStylesOutputDir].
     */
    @get:Internal
    abstract val panoramaStylesSourceDir: DirectoryProperty

    /**
     * Destination directory for compiled Panorama style files.
     * Used when mirroring a changed style file from [panoramaStylesSourceDir]
     * into [contentSyncDir].
     */
    @get:Internal
    abstract val panoramaStylesOutputDir: DirectoryProperty

    /**
     * Root project content directory — the single source of truth for all addon content
     * (committed static assets + gitignored generated panorama outputs).
     *
     * Used to compute relative paths when mirroring individual transpiled files from
     * [panoramaOutputDirectory] (which lives inside this directory) into [contentSyncDir].
     */
    @get:Internal
    abstract val addonContentDir: DirectoryProperty

    /**
     * Live Dota addon content directory (`content/dota_addons/<name>/`).
     * When present, the entire [addonContentDir] is mirrored here after the initial build
     * and individual changed files are mirrored on every hot-path transpile.
     */
    @get:Internal
    abstract val contentSyncDir: DirectoryProperty

    /**
     * When `true`, detailed per-phase timing logs are emitted during hot-path transpilation
     * (parse time, symbol-index rebuild time, file-write time, etc.).
     * Defaults to `false` — only the start/trigger and stop+elapsed statements are logged.
     */
    @get:Internal
    abstract val detailedPerformanceLogging: Property<Boolean>

    // ── Task action ────────────────────────────────────────────────────────

    @TaskAction
    fun watch() {
        // @get:Classpath properties are resolved by Gradle during input fingerprinting
        // before this task action runs, so .files is safe to call here on the task thread.
        // We snapshot them into plain Set<File> before spawning daemon threads so the
        // threads never need to touch Gradle state.
        val resolvedLuaClasspath: Set<File> =
            if (luaEnabled.getOrElse(LUA_ENABLED_DEFAULT)) luaCompileClasspath.files else emptySet()
        val resolvedLuaSourceDirs: List<File> =
            if (luaEnabled.getOrElse(LUA_ENABLED_DEFAULT)) {
                luaSourceDirectories.files.filter { it.isDirectory }
            } else {
                emptyList()
            }
        val resolvedPanoramaClasspath: Set<File> =
            if (panoramaEnabled.getOrElse(
                    PANORAMA_ENABLED_DEFAULT,
                )
            ) {
                panoramaCompileClasspath.files
            } else {
                emptySet()
            }
        val resolvedPanoramaDslClasspath: Set<File> =
            if (panoramaEnabled.getOrElse(PANORAMA_ENABLED_DEFAULT)) {
                panoramaDslClasspath.files
            } else {
                emptySet()
            }
        val resolvedPanoramaScriptExtraClasspath: Set<File> =
            if (panoramaEnabled.getOrElse(PANORAMA_ENABLED_DEFAULT)) {
                panoramaScriptExtraClasspath.files
            } else {
                emptySet()
            }
        val resolvedPanoramaSourceDirs: List<File> =
            if (panoramaEnabled.getOrElse(PANORAMA_ENABLED_DEFAULT)) {
                panoramaSourceDirectories.files.filter { it.isDirectory }
            } else {
                emptyList()
            }

        val threads = mutableListOf<Thread>()

        if (luaEnabled.getOrElse(LUA_ENABLED_DEFAULT)) {
            threads +=
                Thread(
                    { runLuaWatcher(resolvedLuaClasspath, resolvedLuaSourceDirs) },
                    "ktox-dev-lua",
                ).also { it.isDaemon = true }
        }

        if (panoramaEnabled.getOrElse(PANORAMA_ENABLED_DEFAULT)) {
            threads +=
                Thread(
                    {
                        runPanoramaWatcher(
                            resolvedPanoramaClasspath,
                            resolvedPanoramaDslClasspath,
                            resolvedPanoramaScriptExtraClasspath,
                            resolvedPanoramaSourceDirs,
                        )
                    },
                    "ktox-dev-panorama",
                ).also { it.isDaemon = true }
        }

        if (threads.isEmpty()) {
            logger.warn("[ktox dev] Neither Lua nor Panorama is enabled — nothing to watch.")
            return
        }

        threads.forEach { it.start() }
        logger.lifecycle("[ktox dev] Watching for changes. Press Ctrl-C to stop.")

        try {
            threads.forEach { it.join() }
        } catch (_: InterruptedException) {
            threads.forEach { it.interrupt() }
            Thread.currentThread().interrupt()
        }
    }

    // ── Lua watcher ────────────────────────────────────────────────────────

    private fun runLuaWatcher(
        classpath: Set<File>,
        sourceDirs: List<File>,
    ) {
        val luaOutDir = luaOutputDirectory.get().asFile
        val syncDir = if (luaSyncDir.isPresent) luaSyncDir.get().asFile else null

        val session =
            KotlinToLuaWatchSession(
                classpath = classpath,
                sourceDirs = sourceDirs,
                rootNamespace = luaRootNamespace.getOrElse(""),
                skipRequirePackages = luaSkipRequirePackages.getOrElse(emptySet()),
                outDir = luaOutDir,
                copyKtoxLib = luaCopyKtoxLib.getOrElse(true),
                logger = logger,
                detailedPerformanceLogging =
                    detailedPerformanceLogging.getOrElse(
                        DETAILED_PERFORMANCE_LOGGING_DEFAULT,
                    ),
            )

        session.use {
            logger.lifecycle("[ktox dev] Lua: running initial full transpile\u2026")
            session.initialBuild()
            if (syncDir != null) {
                syncDir.mkdirs()
                luaOutDir.mirrorTo(syncDir)
            }
            logger.lifecycle("[ktox dev] Lua: initial build complete \u2014 watching for changes\u2026")

            watchBatched(sourceDirs) { changed, deleted ->
                for (file in changed.filter { it.extension == "kt" }) {
                    logger.lifecycle("[ktox dev] Lua: transpiling ${file.name}\u2026")
                    val start = System.currentTimeMillis()
                    session.onFileChanged(file)
                    val elapsed = System.currentTimeMillis() - start
                    logger.lifecycle("[ktox dev] Lua: re-transpiled ${file.name} in ${elapsed}ms")
                    if (syncDir != null) {
                        val outFile = session.outputFileFor(file)
                        if (outFile.exists()) {
                            val dest = File(syncDir, outFile.relativeTo(luaOutDir).path)
                            dest.parentFile.mkdirs()
                            outFile.copyTo(dest, overwrite = true)
                        }
                    }
                }
                for (file in deleted.filter { it.extension == "kt" }) {
                    val outFile = session.outputFileFor(file)
                    session.onFileDeleted(file)
                    logger.lifecycle("[ktox dev] Lua: removed output for deleted ${file.name}")
                    if (syncDir != null) {
                        File(syncDir, outFile.relativeTo(luaOutDir).path).delete()
                    }
                }
            }
        }
    }

    // ── Panorama / JS watcher ──────────────────────────────────────────────

    private fun runPanoramaWatcher(
        classpath: Set<File>,
        dslClasspath: Set<File>,
        scriptExtraClasspath: Set<File>,
        sourceDirs: List<File>,
    ) {
        fun String.isSass() = this in setOf("scss", "sass")

        fun String.isSassOrCss() = this in setOf("css", "scss", "sass")

        if (!panoramaOutputDirectory.isPresent) {
            logger.warn("[ktox dev] Panorama: outputDirectory not configured \u2014 skipping.")
            return
        }

        val panoOutDir = panoramaOutputDirectory.get().asFile
        val contentDir = if (addonContentDir.isPresent) addonContentDir.get().asFile else null
        val syncDir = if (contentSyncDir.isPresent) contentSyncDir.get().asFile else null
        val layoutSrcDir =
            if (panoramaLayoutSourceDir.isPresent) panoramaLayoutSourceDir.get().asFile else null
        val layoutOutDir =
            if (panoramaLayoutOutputDir.isPresent) panoramaLayoutOutputDir.get().asFile else null
        val stylesSrcDir =
            if (panoramaStylesSourceDir.isPresent) panoramaStylesSourceDir.get().asFile else null
        val stylesOutDir =
            if (panoramaStylesOutputDir.isPresent) panoramaStylesOutputDir.get().asFile else null

        val session =
            KotlinToJsWatchSession(
                classpath = classpath,
                sourceDirs = sourceDirs,
                rootNamespace = panoramaRootNamespace.getOrElse(""),
                skipImportPackages = panoramaSkipImportPackages.getOrElse(emptySet()),
                outDir = panoOutDir,
                useV8 = true,
                copyKtoxLib = true,
                logger = logger,
                detailedPerformanceLogging =
                    detailedPerformanceLogging.getOrElse(
                        DETAILED_PERFORMANCE_LOGGING_DEFAULT,
                    ),
            )

        session.use {
            logger.lifecycle("[ktox dev] Panorama: running initial full transpile\u2026")
            session.initialBuild()
            if (contentDir != null && syncDir != null) {
                syncDir.mkdirs()
                contentDir.mirrorTo(syncDir)
            }
            logger.lifecycle("[ktox dev] Panorama: initial build complete \u2014 watching for changes\u2026")

            // Resolve XmlUtils.toXmlString(DslNode<*>) once per watcher session using the DSL
            // library JARs from dotaXmlDslClasspath.  Null when the DSL classpath is empty
            // or the class/method cannot be found — .dota.xml.kts hot reload is silently
            // skipped in that case.
            val toXmlString: ((File) -> String)? =
                if (layoutSrcDir != null && layoutOutDir != null && dslClasspath.isNotEmpty()) {
                    runCatching {
                        CompileDotaXmlKtsTask.resolveXmlUtilsMethod(
                            dslClasspath,
                            scriptExtraClasspath,
                        )
                    }.getOrElse { e ->
                        logger.warn(
                            "[ktox dev] Panorama: XmlUtils unavailable \u2014 .dota.xml.kts hot reload disabled. $e",
                        )
                        null
                    }
                } else {
                    null
                }

            // The layout/kotlin subdirectory contains helper .kt files that are imported by
            // .dota.xml.kts scripts.  Track which .dota.xml.kts files depend on which .kt
            // files so that saving a helper triggers recompilation of all scripts that use it.
            val layoutKotlinSrcDir: File? =
                layoutSrcDir?.let { File(it, "kotlin").takeIf { d -> d.isDirectory } }
            val layoutDepsMap: MutableMap<File, Set<File>> =
                if (layoutSrcDir != null) buildInitialLayoutDepsMap(layoutSrcDir) else mutableMapOf()

            // Resolve the bundled Dart Sass compiler once per session so that .sass/.scss
            // files are compiled inline on change.  Null when styles are not configured or
            // the compiler is unavailable — SASS hot reload is silently skipped in that case.
            val sassSession: Pair<AutoCloseable, (File) -> String>? =
                if (stylesSrcDir != null && stylesOutDir != null) {
                    runCatching { CompileDotaXmlKtsTask.resolveSassCompileFunction() }
                        .getOrElse { e ->
                            logger.warn(
                                "[ktox dev] Panorama: Sass compiler unavailable \u2014 .sass/.scss hot reload disabled. $e",
                            )
                            null
                        }
                } else {
                    null
                }
            val sassCompilerHandle: AutoCloseable? = sassSession?.first
            val compileSassFile: ((File) -> String)? = sassSession?.second

            // Watch the Kotlin source dirs (for .kt transpilation), the layout source dir
            // (for .dota.xml.kts compilation), and the styles source dir, if configured.
            val allWatchDirs =
                buildList {
                    addAll(sourceDirs)
                    if (layoutSrcDir != null && layoutSrcDir.isDirectory) add(layoutSrcDir)
                    if (stylesSrcDir != null && stylesSrcDir.isDirectory &&
                        stylesSrcDir.canonicalFile != layoutSrcDir?.canonicalFile
                    ) {
                        add(stylesSrcDir)
                    }
                }

            try {
                watchBatched(allWatchDirs) { changed, deleted ->
                    for (file in changed.filter { it.extension == "kt" }) {
                        logger.lifecycle("[ktox dev] Panorama: transpiling ${file.name}\u2026")
                        val start = System.currentTimeMillis()
                        session.onFileChanged(file)
                        val elapsed = System.currentTimeMillis() - start
                        logger.lifecycle("[ktox dev] Panorama: re-transpiled ${file.name} in ${elapsed}ms")
                        if (contentDir != null && syncDir != null) {
                            val outFile = session.outputFileFor(file)
                            if (outFile.exists()) {
                                val rel = outFile.relativeTo(contentDir)
                                val dest = File(syncDir, rel.path)
                                dest.parentFile.mkdirs()
                                outFile.copyTo(dest, overwrite = true)
                            }
                        }
                        // When a layout dependency .kt file changes, recompile every
                        // .dota.xml.kts script that imports it so the developer sees the
                        // updated XML output without having to touch the script file.
                        if (layoutSrcDir != null && layoutOutDir != null &&
                            layoutKotlinSrcDir != null
                        ) {
                            val canonicalKt = file.canonicalFile
                            for ((ktsFile, deps) in layoutDepsMap) {
                                if (canonicalKt in deps && ktsFile.exists()) {
                                    logger.lifecycle(
                                        "[ktox dev] Panorama: recompiling layout ${ktsFile.name}" +
                                            " (dependency ${file.name} changed)\u2026",
                                    )
                                    val ktsStart = System.currentTimeMillis()
                                    compileDotaXmlKtsFile(
                                        ktsFile,
                                        layoutSrcDir,
                                        layoutOutDir,
                                        contentDir,
                                        syncDir,
                                        toXmlString,
                                    )
                                    val ktsElapsed = System.currentTimeMillis() - ktsStart
                                    logger.lifecycle(
                                        "[ktox dev] Panorama: recompiled ${ktsFile.name} in ${ktsElapsed}ms",
                                    )
                                }
                            }
                        }
                    }
                    for (file in deleted.filter { it.extension == "kt" }) {
                        val outFile = session.outputFileFor(file)
                        session.onFileDeleted(file)
                        logger.lifecycle("[ktox dev] Panorama: removed output for deleted ${file.name}")
                        if (contentDir != null && syncDir != null) {
                            File(syncDir, outFile.relativeTo(contentDir).path).delete()
                        }
                    }

                    // Handle layout source directory changes (.dota.xml.kts and plain .xml).
                    if (layoutSrcDir != null && layoutOutDir != null) {
                        for (file in changed.filter { it.name.endsWith(".dota.xml.kts") }) {
                            logger.lifecycle("[ktox dev] Panorama: recompiling layout ${file.name}\u2026")
                            val start = System.currentTimeMillis()
                            compileDotaXmlKtsFile(
                                file,
                                layoutSrcDir,
                                layoutOutDir,
                                contentDir,
                                syncDir,
                                toXmlString,
                            )
                            val elapsed = System.currentTimeMillis() - start
                            logger.lifecycle("[ktox dev] Panorama: recompiled ${file.name} in ${elapsed}ms")
                            // Refresh the dependency map entry so that any newly added or
                            // removed imports are tracked for the next batch.
                            if (layoutKotlinSrcDir != null) {
                                layoutDepsMap[file.canonicalFile] =
                                    parseLayoutDepsForKts(file, layoutKotlinSrcDir)
                            }
                        }
                        for (file in deleted.filter { it.name.endsWith(".dota.xml.kts") }) {
                            val outputName = file.name.removeSuffix(".dota.xml.kts") + ".xml"
                            val relParent = file.relativeTo(layoutSrcDir).parentFile
                            val outSubDir =
                                if (relParent != null) File(layoutOutDir, relParent.path) else layoutOutDir
                            val outFile = File(outSubDir, outputName)
                            outFile.delete()
                            logger.lifecycle("[ktox dev] Panorama: removed output for deleted ${file.name}")
                            if (contentDir != null && syncDir != null) {
                                File(syncDir, outFile.relativeTo(contentDir).path).delete()
                            }
                        }

                        // Handle plain .xml layout file changes.
                        for (file in changed.filter {
                            it.name.endsWith(".xml") &&
                                !it.name.endsWith(".dota.xml.kts")
                        }) {
                            val relParent = file.relativeTo(layoutSrcDir).parentFile
                            val outSubDir =
                                if (relParent != null) File(layoutOutDir, relParent.path) else layoutOutDir
                            outSubDir.mkdirs()
                            val outFile = File(outSubDir, file.name)
                            file.copyTo(outFile, overwrite = true)
                            logger.lifecycle("[ktox dev] Panorama: copied layout ${file.name}")
                            if (contentDir != null && syncDir != null) {
                                val rel = outFile.relativeTo(contentDir)
                                val dest = File(syncDir, rel.path)
                                dest.parentFile.mkdirs()
                                outFile.copyTo(dest, overwrite = true)
                            }
                        }
                        for (file in deleted.filter {
                            it.name.endsWith(".xml") &&
                                !it.name.endsWith(".dota.xml.kts")
                        }) {
                            val relParent = file.relativeTo(layoutSrcDir).parentFile
                            val outSubDir =
                                if (relParent != null) File(layoutOutDir, relParent.path) else layoutOutDir
                            val outFile = File(outSubDir, file.name)
                            outFile.delete()
                            logger.lifecycle("[ktox dev] Panorama: removed output for deleted ${file.name}")
                            if (contentDir != null && syncDir != null) {
                                File(syncDir, outFile.relativeTo(contentDir).path).delete()
                            }
                        }
                    }

                    // Handle styles source directory changes (.css copied directly;
                    // .sass/.scss compiled via the Dart Sass embedded host).
                    if (stylesSrcDir != null && stylesOutDir != null) {
                        for (file in changed.filter {
                            it.extension == "css" && it.canonicalPath.startsWith(stylesSrcDir.canonicalPath)
                        }) {
                            val rel = file.relativeTo(stylesSrcDir)
                            val outFile = File(stylesOutDir, rel.path)
                            outFile.parentFile.mkdirs()
                            file.copyTo(outFile, overwrite = true)
                            logger.lifecycle("[ktox dev] Panorama: copied style ${file.name}")
                            if (contentDir != null && syncDir != null) {
                                val dest = File(syncDir, outFile.relativeTo(contentDir).path)
                                dest.parentFile.mkdirs()
                                outFile.copyTo(dest, overwrite = true)
                            }
                        }
                        if (compileSassFile != null) {
                            for (file in changed.filter {
                                it.extension.isSass() &&
                                    it.canonicalPath.startsWith(stylesSrcDir.canonicalPath)
                            }) {
                                logger.lifecycle("[ktox dev] Panorama: compiling style ${file.name}\u2026")
                                val start = System.currentTimeMillis()
                                val relParent = file.relativeTo(stylesSrcDir).parentFile
                                val outSubDir =
                                    if (relParent != null) {
                                        File(
                                            stylesOutDir,
                                            relParent.path,
                                        )
                                    } else {
                                        stylesOutDir
                                    }
                                outSubDir.mkdirs()
                                val outFile = File(outSubDir, file.nameWithoutExtension + ".css")
                                runCatching { outFile.writeText(compileSassFile(file)) }
                                    .onSuccess {
                                        val elapsed = System.currentTimeMillis() - start
                                        logger.lifecycle(
                                            "[ktox dev] Panorama: compiled ${file.name} in ${elapsed}ms",
                                        )
                                        if (contentDir != null && syncDir != null) {
                                            val dest = File(syncDir, outFile.relativeTo(contentDir).path)
                                            dest.parentFile.mkdirs()
                                            outFile.copyTo(dest, overwrite = true)
                                        }
                                    }.onFailure { e ->
                                        logger.error(
                                            "[ktox dev] Panorama: failed to compile ${file.name}: $e",
                                        )
                                    }
                            }
                        }
                        deleted
                            .filter { it.extension.isSassOrCss() }
                            .filter { it.canonicalPath.startsWith(stylesSrcDir.canonicalPath) }
                            .filter { it.extension != "map" }
                            .map { it.relativeTo(stylesSrcDir) }
                            .forEach { rel ->
                                val outFile = File(stylesOutDir, rel.path)
                                outFile.delete()
                                logger.lifecycle(
                                    "[ktox dev] Panorama: removed style output for deleted ${rel.name}",
                                )
                                if (contentDir != null && syncDir != null) {
                                    File(syncDir, outFile.relativeTo(contentDir).path).delete()
                                }
                            }
                    }
                }
            } finally {
                sassCompilerHandle?.close()
            }
        }
    }

    /**
     * Compiles a single `.dota.xml.kts` layout script and writes the resulting `.xml` file,
     * then mirrors it to [syncDir] if configured.
     *
     * [toXmlString] is the pre-resolved script evaluator obtained via
     * [CompileDotaXmlKtsTask.resolveXmlUtilsMethod] — it evaluates the `.dota.xml.kts` script
     * with the Kotlin scripting host and serializes the collected `DslNode` tree to XML via
     * `XmlUtils.toXmlString(DslNode<*>)`.  When `null` (DSL classpath unavailable),
     * this function logs a warning and returns without writing any output.
     */
    private fun compileDotaXmlKtsFile(
        ktsFile: File,
        layoutSrcDir: File,
        layoutOutDir: File,
        contentDir: File?,
        syncDir: File?,
        toXmlString: ((File) -> String)?,
    ) {
        if (toXmlString == null) {
            logger.warn("[ktox dev] Panorama: DSL classpath not available \u2014 skipping ${ktsFile.name}")
            return
        }

        val xmlString =
            runCatching { toXmlString(ktsFile) }.getOrElse {
                logger.error("[ktox dev] Panorama: failed to compile ${ktsFile.name}: ${it.cause ?: it}")
                return
            }

        val outputName = ktsFile.name.removeSuffix(".dota.xml.kts") + ".xml"
        val relParent = ktsFile.relativeTo(layoutSrcDir).parentFile
        val outSubDir = if (relParent != null) File(layoutOutDir, relParent.path) else layoutOutDir
        outSubDir.mkdirs()
        val outFile = File(outSubDir, outputName)
        outFile.writeText(xmlString)

        if (contentDir != null && syncDir != null && outFile.exists()) {
            val rel = outFile.relativeTo(contentDir)
            val dest = File(syncDir, rel.path)
            dest.parentFile.mkdirs()
            outFile.copyTo(dest, overwrite = true)
        }
    }

    // ── Shared helpers ─────────────────────────────────────────────────────

    /**
     * Parses `import` statements from a `.dota.xml.kts` file and resolves each one to a
     * `.kt` source file under [layoutKotlinSrcDir].  Only imports that map to an existing
     * source file are returned; library / wildcard imports are silently skipped.
     *
     * This is used to build the dependency map that enables live re-compilation of layout
     * scripts when a helper `.kt` file they import is changed during a dev session.
     */
    private fun parseLayoutDepsForKts(
        ktsFile: File,
        layoutKotlinSrcDir: File,
    ): Set<File> =
        runCatching {
            ktsFile
                .readLines()
                // Only genuine top-level import declarations; skip comments and blank lines.
                .filter { line ->
                    val trimmed = line.trimStart()
                    trimmed.startsWith("import ") && !trimmed.startsWith("//")
                }
                .mapNotNull { line ->
                    // Extract the fully-qualified name, stopping at any alias ("as"), alias
                    // keyword, or spurious whitespace.  Also strip any trailing semicolons
                    // that are technically allowed (though uncommon) in Kotlin source.
                    val importName =
                        line.removePrefix("import ").trim().substringBefore(" ").trimEnd(';')
                    // Skip wildcard imports (e.g. "import com.example.*") — they cannot be
                    // mapped to a single source file.
                    if (importName.endsWith(".*")) return@mapNotNull null
                    val candidate =
                        File(layoutKotlinSrcDir, importName.replace('.', File.separatorChar) + ".kt")
                    if (candidate.isFile) candidate.canonicalFile else null
                }.toSet()
        }.getOrElse { emptySet() }

    /**
     * Scans [layoutSrcDir] for all `.dota.xml.kts` files and returns a mutable map from
     * each script's canonical [File] to the set of layout dependency `.kt` files it imports.
     *
     * The map is built once at the start of a dev session and updated in the watch loop
     * whenever a `.dota.xml.kts` file itself changes (so new or removed imports are tracked).
     */
    private fun buildInitialLayoutDepsMap(layoutSrcDir: File): MutableMap<File, Set<File>> {
        val layoutKotlinSrcDir = File(layoutSrcDir, "kotlin")
        if (!layoutKotlinSrcDir.isDirectory) return mutableMapOf()
        return layoutSrcDir
            .walkTopDown()
            .filter { it.name.endsWith(".dota.xml.kts") }
            .associateTo(mutableMapOf()) { ktsFile ->
                ktsFile.canonicalFile to parseLayoutDepsForKts(ktsFile, layoutKotlinSrcDir)
            }
    }

    /**
     * Copies every file from `this` directory tree into [dest], preserving relative paths.
     * Existing files in [dest] that are not present in `this` are left untouched (unlike
     * a full Sync).  Suitable for the hot-path initial mirror and incremental file copies.
     */
    private fun File.mirrorTo(dest: File) {
        walkTopDown().forEach { src ->
            if (src.isFile) {
                val rel = src.relativeTo(this)
                val dst = File(dest, rel.path)
                dst.parentFile.mkdirs()
                src.copyTo(dst, overwrite = true)
            }
        }
    }

    // ── Shared watch infrastructure ────────────────────────────────────────

    /**
     * Watch [sourceDirs] recursively.  File-system events are collected into a batch
     * for [DEBOUNCE_MS] milliseconds after the first event in the batch, then the
     * accumulated set of changed and deleted files is delivered to [onBatch] as a
     * single call.  This coalesces rapid multi-file saves (IDE format-on-save, etc.)
     * into one transpile pass.
     *
     * New directories created at runtime are registered automatically.
     * Blocks until the current thread is interrupted.
     */
    private fun watchBatched(
        sourceDirs: Collection<File>,
        onBatch: (changed: Set<File>, deleted: Set<File>) -> Unit,
    ) {
        val watchService = FileSystems.getDefault().newWatchService()
        val keyToDir = mutableMapOf<WatchKey, Path>()

        fun register(dir: Path) {
            val key = dir.register(watchService, ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE)
            keyToDir[key] = dir
        }

        for (srcDir in sourceDirs) {
            if (!srcDir.isDirectory) continue
            Files
                .walk(srcDir.toPath())
                .filter { Files.isDirectory(it) }
                .forEach { register(it) }
        }

        fun drainKey(
            key: WatchKey,
            changed: MutableSet<File>,
            deleted: MutableSet<File>,
        ) {
            val dir =
                keyToDir[key] ?: run {
                    key.reset()
                    return
                }
            for (event in key.pollEvents()) {
                if (event.kind() == OVERFLOW) continue
                @Suppress("UNCHECKED_CAST")
                val name = (event as java.nio.file.WatchEvent<Path>).context()
                val path = dir.resolve(name)
                val file = path.toFile()
                if (event.kind() == ENTRY_CREATE && Files.isDirectory(path)) {
                    register(path)
                }
                when (event.kind()) {
                    ENTRY_CREATE, ENTRY_MODIFY -> {
                        changed.add(file)
                        deleted.remove(file)
                    }

                    ENTRY_DELETE -> {
                        deleted.add(file)
                        changed.remove(file)
                    }
                }
            }
            key.reset()
        }

        try {
            while (!Thread.currentThread().isInterrupted) {
                // Block until at least one event arrives.
                val firstKey = watchService.take()

                val changed = mutableSetOf<File>()
                val deleted = mutableSetOf<File>()
                drainKey(firstKey, changed, deleted)

                // Debounce: drain additional events that arrive within DEBOUNCE_MS.
                val deadline = System.currentTimeMillis() + DEBOUNCE_MS
                while (true) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0) break
                    val nextKey = watchService.poll(remaining, TimeUnit.MILLISECONDS) ?: break
                    drainKey(nextKey, changed, deleted)
                }

                if (changed.isNotEmpty() || deleted.isNotEmpty()) {
                    onBatch(changed, deleted)
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            watchService.close()
        }
    }

    companion object {
        /** Milliseconds to wait for additional events before processing a batch. */
        private const val DEBOUNCE_MS = 50L
    }
}
