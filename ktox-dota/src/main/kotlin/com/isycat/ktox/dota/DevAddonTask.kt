package com.isycat.ktox.dota

import com.isycat.ktox.js.KotlinToJsWatchSession
import com.isycat.ktox.lua.KotlinToLuaWatchSession
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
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
 * Panorama/JS source trees **in parallel** (each on its own daemon thread), then
 * watches both source trees continuously for changes and blocks until the process
 * is interrupted (Ctrl-C).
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
 * Task id: `devAddon`
 */
@DisableCachingByDefault(because = "devAddon is a blocking watch task — it must never be cached or skipped")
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

    @get:Internal
    abstract val luaClasspath: ConfigurableFileCollection

    @get:Internal
    abstract val luaOutputDirectory: DirectoryProperty

    @get:Internal
    abstract val luaRootNamespace: Property<String>

    @get:Internal
    abstract val luaSkipRequirePackages: SetProperty<String>

    @get:Internal
    abstract val luaCopyKtoxLib: Property<Boolean>

    // ── Panorama / JS configuration ────────────────────────────────────────

    /** When `false`, Panorama/JS watching/transpilation is skipped. */
    @get:Internal
    abstract val panoramaEnabled: Property<Boolean>

    @get:Internal
    abstract val panoramaSourceDirectories: ConfigurableFileCollection

    @get:Internal
    abstract val panoramaClasspath: ConfigurableFileCollection

    @get:Internal
    abstract val panoramaOutputDirectory: DirectoryProperty

    @get:Internal
    abstract val panoramaRootNamespace: Property<String>

    @get:Internal
    abstract val panoramaSkipImportPackages: SetProperty<String>

    // ── Task action ────────────────────────────────────────────────────────

    @TaskAction
    fun watch() {
        // Resolve all Gradle-backed file collections HERE, on the task-action thread, while
        // it holds the exclusive configuration-resolution lock.  Daemon threads must NOT call
        // .files on a ConfigurableFileCollection that is backed by a project configuration
        // (e.g. compileClasspath) — doing so off-thread throws
        //   DefaultConfiguration$IllegalResolutionException:
        //   "Resolution of the configuration was attempted without an exclusive lock."
        val resolvedLuaClasspath: Set<File> =
            if (luaEnabled.getOrElse(false)) luaClasspath.files else emptySet()
        val resolvedLuaSourceDirs: List<File> =
            if (luaEnabled.getOrElse(false))
                luaSourceDirectories.files.filter { it.isDirectory }
            else
                emptyList()
        val resolvedPanoramaClasspath: Set<File> =
            if (panoramaEnabled.getOrElse(false)) panoramaClasspath.files else emptySet()
        val resolvedPanoramaSourceDirs: List<File> =
            if (panoramaEnabled.getOrElse(false))
                panoramaSourceDirectories.files.filter { it.isDirectory }
            else
                emptyList()

        val threads = mutableListOf<Thread>()

        if (luaEnabled.getOrElse(false)) {
            threads +=
                Thread(
                    { runLuaWatcher(resolvedLuaClasspath, resolvedLuaSourceDirs) },
                    "ktox-dev-lua",
                ).also { it.isDaemon = true }
        }

        if (panoramaEnabled.getOrElse(false)) {
            threads +=
                Thread(
                    { runPanoramaWatcher(resolvedPanoramaClasspath, resolvedPanoramaSourceDirs) },
                    "ktox-dev-panorama",
                ).also { it.isDaemon = true }
        }

        if (threads.isEmpty()) {
            logger.warn("[ktox devAddon] Neither Lua nor Panorama is enabled — nothing to watch.")
            return
        }

        threads.forEach { it.start() }
        logger.lifecycle("[ktox devAddon] Watching for changes. Press Ctrl-C to stop.")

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
        val session =
            KotlinToLuaWatchSession(
                classpath = classpath,
                sourceDirs = sourceDirs,
                rootNamespace = luaRootNamespace.getOrElse(""),
                skipRequirePackages = luaSkipRequirePackages.getOrElse(emptySet()),
                outDir = luaOutputDirectory.get().asFile,
                copyKtoxLib = luaCopyKtoxLib.getOrElse(true),
                logger = logger,
            )

        session.use {
            logger.lifecycle("[ktox devAddon] Lua: running initial full transpile\u2026")
            session.initialBuild()
            logger.lifecycle("[ktox devAddon] Lua: initial build complete \u2014 watching for changes\u2026")

            watchBatched(sourceDirs) { changed, deleted ->
                for (file in changed.filter { it.extension == "kt" }) {
                    session.onFileChanged(file)
                    logger.lifecycle("[ktox devAddon] Lua: re-transpiled ${file.name}")
                }
                for (file in deleted.filter { it.extension == "kt" }) {
                    session.onFileDeleted(file)
                    logger.lifecycle("[ktox devAddon] Lua: removed output for deleted ${file.name}")
                }
            }
        }
    }

    // ── Panorama / JS watcher ──────────────────────────────────────────────

    private fun runPanoramaWatcher(
        classpath: Set<File>,
        sourceDirs: List<File>,
    ) {
        if (!panoramaOutputDirectory.isPresent) {
            logger.warn("[ktox devAddon] Panorama: outputDirectory not configured \u2014 skipping.")
            return
        }

        val session =
            KotlinToJsWatchSession(
                classpath = classpath,
                sourceDirs = sourceDirs,
                rootNamespace = panoramaRootNamespace.getOrElse(""),
                skipImportPackages = panoramaSkipImportPackages.getOrElse(emptySet()),
                outDir = panoramaOutputDirectory.get().asFile,
                useV8 = true,
                logger = logger,
            )

        session.use {
            logger.lifecycle("[ktox devAddon] Panorama: running initial full transpile\u2026")
            session.initialBuild()
            logger.lifecycle("[ktox devAddon] Panorama: initial build complete \u2014 watching for changes\u2026")

            watchBatched(sourceDirs) { changed, deleted ->
                for (file in changed.filter { it.extension == "kt" }) {
                    session.onFileChanged(file)
                    logger.lifecycle("[ktox devAddon] Panorama: re-transpiled ${file.name}")
                }
                for (file in deleted.filter { it.extension == "kt" }) {
                    session.onFileDeleted(file)
                    logger.lifecycle("[ktox devAddon] Panorama: removed output for deleted ${file.name}")
                }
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
            Files.walk(srcDir.toPath())
                .filter { Files.isDirectory(it) }
                .forEach { register(it) }
        }

        fun drainKey(key: WatchKey, changed: MutableSet<File>, deleted: MutableSet<File>) {
            val dir = keyToDir[key] ?: run { key.reset(); return }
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
                    ENTRY_CREATE, ENTRY_MODIFY -> { changed.add(file); deleted.remove(file) }
                    ENTRY_DELETE -> { deleted.add(file); changed.remove(file) }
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
