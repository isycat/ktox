package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.core.withTranspilerClassLoader
import com.isycat.ktox.lua.transpiler.LuaFileTranspiler
import org.gradle.api.logging.Logger
import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * Long-lived watch session for the `dev` live build.
 *
 * Maintains an in-memory cache of parsed [KtFile] instances for every Kotlin source file.
 * When a file changes **only that file is re-parsed**; all other PSI trees are reused from
 * the cache.  The symbol index is rebuilt from the cached PSI (zero disk I/O) so the
 * turnaround from a save event to a fresh `.lua` file on disk is just:
 *
 * ```
 *   1 × parseFile(changedFile)        — parse the changed file only
 *   N × ktFile.packageFqName (cache)  — iterate cached PSI for the symbol index
 *   1 × LuaFileTranspiler.transpileWithMapping()
 *   1 × outFile.writeText(result)
 * ```
 *
 * Create one session per Lua sub-project, call [initialBuild] once, then route
 * file-system events to [onFileChanged] / [onFileDeleted].
 *
 * The session is [AutoCloseable]; always close it when done to release the
 * underlying [KotlinToLuaTranspiler] and its PSI environment.
 */
class KotlinToLuaWatchSession(
    classpath: Iterable<File> = emptyList(),
    private val sourceDirs: Collection<File>,
    private val rootNamespace: String,
    private val skipRequirePackages: Set<String>,
    private val outDir: File,
    private val copyKtoxLib: Boolean = true,
    private val excludeFileAnnotations: Set<String> = emptySet(),
    /** Output-relative paths the ORPHAN SWEEP must never delete (other tooling's generated files). */
    private val preserveOutputs: Set<String> = emptySet(),
    private val logger: Logger? = null,
    private val detailedPerformanceLogging: Boolean = true,
    /**
     * Kotlin sources of local project dependencies — RESOLUTION context only, parsed beside the
     * sources and never transpiled, exactly the full build's `resolutionSources`. Without them a
     * shared module's declarations reach this session only through its jar, and every decision
     * the full build takes from their source (a value class's erasure, a wire field's shape) came
     * out differently in dev.
     */
    private val resolutionSourceDirs: Collection<File> = emptyList(),
) : AutoCloseable {
    private val transpiler = KotlinToLuaTranspiler(classpath)

    /** Compile classpath, retained to extract @KtoxLibrarySource `.lua` bundled in dependency JARs. */
    private val classpathFiles: List<File> = classpath.toList()

    /**
     * FQN → require-path index of library symbols bundled in dependency JARs (e.g. `onGameEvent` in
     * OnGameEvent.kt). Merged into every symbol index so that imports of those symbols emit the right
     * `ktox_require(...)` — exactly as the full build does (TranspileLuaWorkAction). Without it the dev
     * watcher transpiles, say, WaveDefense.lua WITHOUT the `ktox_require("…/OnGameEvent")` line, and the
     * global is never loaded (`attempt to call global 'onGameEvent' (a nil value)`). Read once — the
     * classpath is fixed for the session.
     */
    private val librarySymbolIndex: Map<String, String> =
        KtoxLibrarySources.readLibrarySymbolIndex(LanguageType.LUA, classpathFiles)

    /**
     * Parse cache: absolute path → (original [File], parsed [KtFile]).
     * Only the entry for a changed file is replaced on each [onFileChanged] call.
     */
    private val fileCache = linkedMapOf<String, Pair<File, KtFile>>()

    /** Absolute paths of the [fileCache] entries that are resolution context, never output. */
    private val resolutionPaths = mutableSetOf<String>()

    /** Most recent symbol index, rebuilt from [fileCache] after every mutation. */
    private var symbolIndex: Map<String, String> = emptyMap()

    // ── Public API ─────────────────────────────────────────────────────────

    /**
     * Parse every source file, build the initial symbol index, copy runtime
     * libraries, extract dependency-JAR library sources, and transpile all files.
     * Must be called before any file-change callbacks.
     *
     * This mirrors the full-build [com.isycat.ktox.core.gradle.KtoxTranspileRunner] so the dev loop
     * has identical coverage (the only intentional difference between dev and the full build is that
     * dev skips the consumer's full packaging step). In particular it must extract `@KtoxLibrarySource` `.lua`
     * bundled in dependency JARs (e.g. a library's event-helper sources) — otherwise those runtime
     * globals are simply absent and a clean dev build crashes at load with a nil global.
     */
    fun initialBuild() {
        outDir.mkdirs()
        val allFiles = collectKtFiles()
        val sourcePaths = allFiles.map { it.absolutePath }.toSet()
        val resolutionFiles = collectResolutionFiles().filter { it.absolutePath !in sourcePaths }

        // Parse all files and populate the cache — resolution context included, as the runner does.
        fileCache.clear()
        resolutionPaths.clear()
        for (f in allFiles) fileCache[f.absolutePath] = f to transpiler.parseFile(f)
        for (f in resolutionFiles) {
            fileCache[f.absolutePath] = f to transpiler.parseFile(f)
            resolutionPaths += f.absolutePath
        }

        symbolIndex = buildIndexFromCache()

        val runtimeLibNames = mutableSetOf<String>()
        if (copyKtoxLib) {
            copyResource("ktox-lib.lua")
            // The full build's scan (TranspileLuaWorkAction): it constructs no lowering, so the
            // cached trees reach the transpile below still pristine.
            for (lib in KotlinToLuaTranspiler.detectStdlibLibs(fileCache.values.map { it.second })) {
                runtimeLibNames += lib
                copyResource("$lib.lua")
            }
        }

        // Runner step 1 — extract target-language library sources bundled in dependency JARs
        // (those carrying a META-INF/ktox-lua-library.properties descriptor), e.g. a library's
        // onGameEvent. Without this the global is undefined in dev builds.
        val extractedLibraryPaths =
            KtoxLibrarySources.copyFromJars(LanguageType.LUA, classpathFiles, outDir, overwrite = true)

        for (f in allFiles) transpileFile(f)

        // Runner step 3.5 — gap-fill runtime libs (ktox_math, …) that are required only by the
        // extracted library `.lua` above (or other transpiled output), which the source-only
        // detectStdlibLibs scan above wouldn't see.
        if (copyKtoxLib) {
            for (lib in KotlinToLuaTranspiler.detectDeployedRuntimeLibs(outDir)) {
                runtimeLibNames += lib
                if (!File(outDir, "$lib.lua").exists()) copyResource("$lib.lua")
            }
        }

        // Runner step 5 — orphan sweep (the accuracy guarantee, identical to the full build):
        // any *.lua nothing above accounts for is a stale artifact of a deleted/renamed source
        // or an earlier session/build state, and must go before it reaches the live addon.
        val keep = mutableSetOf<String>()
        if (copyKtoxLib) keep += "ktox-lib.lua"
        keep += runtimeLibNames.map { "$it.lua" }
        keep += extractedLibraryPaths
        keep += preserveOutputs
        for (f in allFiles) {
            val ktFile = fileCache[f.absolutePath]?.second ?: continue
            if (KtoxTranspileRunner.isExcludedByFileAnnotation(ktFile, excludeFileAnnotations)) continue
            keep += resolveRelativePath(f).removeSuffix(".kt") + ".lua"
        }
        KtoxTranspileRunner.sweepStaleOutputs(outDir, "lua", keep)
    }

    /**
     * Re-transpile [file] after it was modified or created.
     *
     * Only [file] is re-parsed; every other cached [KtFile] is reused verbatim.
     * The symbol index is rebuilt from the cache (no disk reads for other files).
     * A resolution source is re-parsed and re-indexed, and emits nothing.
     */
    fun onFileChanged(file: File) {
        if (detailedPerformanceLogging) {
            logger?.lifecycle(
                "[ktox dev] Lua:   cache size = ${fileCache.size} files",
            )
        }

        val tParse = System.currentTimeMillis()
        fileCache[file.absolutePath] = file to transpiler.parseFile(file)
        if (detailedPerformanceLogging) {
            logger?.lifecycle(
                "[ktox dev] Lua:   parseFile       = ${System.currentTimeMillis() - tParse}ms",
            )
        }

        val tIndex = System.currentTimeMillis()
        symbolIndex = buildIndexFromCache()
        if (detailedPerformanceLogging) {
            logger?.lifecycle(
                "[ktox dev] Lua:   buildSymbolIndex = ${System.currentTimeMillis() - tIndex}ms  (${symbolIndex.size} symbols)",
            )
        }
        if (file.absolutePath in resolutionPaths) return

        val tTranspile = System.currentTimeMillis()
        transpileFile(file)
        if (detailedPerformanceLogging) {
            logger?.lifecycle(
                "[ktox dev] Lua:   transpileFile   = ${System.currentTimeMillis() - tTranspile}ms",
            )
        }
    }

    /**
     * Remove the Lua output for [file] and evict it from the parse cache.
     */
    fun onFileDeleted(file: File) {
        fileCache.remove(file.absolutePath)
        symbolIndex = buildIndexFromCache()
        if (resolutionPaths.remove(file.absolutePath)) return
        val outFile = outputFileFor(file)
        if (outFile.exists() && !outFile.delete()) {
            logger?.warn("[ktox dev] Lua: could not delete stale output ${outFile.absolutePath}")
        }
    }

    /** Whether [file] lies under one of this session's resolution-only source directories. */
    fun isResolutionSource(file: File): Boolean = resolutionSourceDirs.any { file.startsWith(it) }

    /**
     * Returns the output [File] that [onFileChanged] / [onFileDeleted] would write/delete for
     * the given [sourceFile].  The file may or may not exist on disk.
     */
    fun outputFileFor(sourceFile: File): File =
        File(outDir, resolveRelativePath(sourceFile).removeSuffix(".kt") + ".lua")

    override fun close() = transpiler.close()

    // ── Private helpers ────────────────────────────────────────────────────

    /**
     * Build the symbol index from the in-memory [fileCache], merged with [librarySymbolIndex] so that
     * imports of dependency-JAR library symbols (e.g. onGameEvent) emit the correct `ktox_require(...)`
     * — matching the full build (TranspileLuaWorkAction: `projectSymbolIndex + librarySymbolIndex`).
     */
    private fun buildIndexFromCache(): Map<String, String> =
        transpiler.buildSymbolIndexFromParsed(
            fileCache.values.asIterable(),
            sourceDirs,
            rootNamespace,
        ) + librarySymbolIndex

    private fun transpileFile(file: File) {
        try {
            val relativePath = resolveRelativePath(file)
            val allParsedFiles = fileCache.values.map { it.second }
            val ktFile = fileCache[file.absolutePath]?.second ?: return
            // Same exclusion as the full build: files carrying a configured file-level annotation
            // are build-time data, not runtime code (see the transpile task's excludeFileAnnotations).
            if (excludeFileAnnotations.isNotEmpty() &&
                ktFile.fileAnnotationList
                    ?.annotationEntries
                    ?.any { it.shortName?.asString() in excludeFileAnnotations } == true
            ) {
                return
            }

            val tLua = System.currentTimeMillis()
            val result =
                withTranspilerClassLoader(transpiler.classpathClassLoader) {
                    LuaFileTranspiler(
                        ktFile,
                        skipRequirePackages,
                        rootNamespace,
                        symbolIndex,
                        relativePath,
                        allParsedFiles,
                        logger = { msg -> logger?.lifecycle(msg) },
                    ).transpileWithMapping()
                }
            if (detailedPerformanceLogging) {
                logger?.lifecycle(
                    "[ktox dev] Lua:     LuaFileTranspiler = ${System.currentTimeMillis() - tLua}ms  (allFiles=${allParsedFiles.size})",
                )
            }
            com.isycat.ktox.core.KtoxTiming.dumpCounters("dev:${file.name}")

            val outFile = File(outDir, relativePath.removeSuffix(".kt") + ".lua")
            if (result.content.isBlank() && outFile.exists()) {
                // The source now emits nothing - its previous output is stale.
                outFile.delete()
            }
            if (result.content.isNotBlank()) {
                val tWrite = System.currentTimeMillis()
                outFile.parentFile?.mkdirs()
                outFile.writeText(result.content)
                if (detailedPerformanceLogging) {
                    logger?.lifecycle(
                        "[ktox dev] Lua:     writeText         = ${System.currentTimeMillis() - tWrite}ms  (${result.content.length} chars)",
                    )
                }
            }
        } catch (e: Exception) {
            logger?.warn("[ktox dev] Lua: failed to transpile ${file.name}: ${e.message}")
        }
    }

    private fun collectKtFiles(): List<File> =
        sourceDirs
            .filter { it.isDirectory }
            .flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension == "kt" } }

    private fun collectResolutionFiles(): List<File> =
        resolutionSourceDirs
            .filter { it.isDirectory }
            .flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.extension == "kt" } }

    private fun resolveRelativePath(file: File): String {
        for (srcDir in sourceDirs) {
            if (file.startsWith(srcDir)) {
                val relative = file.relativeTo(srcDir).invariantSeparatorsPath
                if (rootNamespace.isNotEmpty()) {
                    val prefix = rootNamespace.replace('.', '/') + "/"
                    if (relative.startsWith(prefix)) return relative.removePrefix(prefix)
                }
                return relative
            }
        }
        return file.name
    }

    private fun copyResource(name: String) {
        KotlinToLuaWatchSession::class.java.classLoader.getResourceAsStream(name)?.use { stream ->
            File(outDir, name).outputStream().use { stream.copyTo(it) }
        }
    }
}
