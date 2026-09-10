package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.core.withTranspilerClassLoader
import com.isycat.ktox.js.targets.v8.V8JsFileTranspiler
import com.isycat.ktox.js.transpiler.JsFileTranspiler
import org.gradle.api.logging.Logger
import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * Long-lived watch session for the `dev` live build — JavaScript side.
 *
 * Mirrors [com.isycat.ktox.lua.KotlinToLuaWatchSession] for the JS/V8 target.
 * Maintains an in-memory [KtFile] cache so that **only the changed file is ever
 * re-parsed**; all other PSI trees are reused verbatim.  The symbol index is
 * rebuilt entirely from the cache (zero disk I/O for unchanged files).
 *
 * @param useV8 When `true` (the default for inline-script targets) the session uses
 *   [V8JsFileTranspiler]; when `false` it uses the ESModule [JsFileTranspiler].
 * @param copyKtoxLib When `true` (the default for inline-script targets), companion runtime
 *   libraries detected by [KotlinToJsTranspiler.detectStdlibLibs] are copied into
 *   [outDir] during [initialBuild].  Set to `false` for shared/library modules that
 *   do not need the runtime helpers deployed alongside their output.
 */
class KotlinToJsWatchSession(
    classpath: Iterable<File> = emptyList(),
    private val sourceDirs: Collection<File>,
    private val rootNamespace: String,
    private val skipImportPackages: Set<String>,
    private val outDir: File,
    private val useV8: Boolean = true,
    private val copyKtoxLib: Boolean = true,
    /** Extra companion libs to always deploy (same as the task's additionalCompanionLibs). */
    private val additionalCompanionLibs: Set<String> = emptySet(),
    /** Same exclusion the full build applies (files carrying these markers are build-time data). */
    private val excludeFileAnnotations: Set<String> = emptySet(),
    /** Output-relative paths the ORPHAN SWEEP must never delete (other tooling's generated files). */
    private val preserveOutputs: Set<String> = emptySet(),
    private val logger: Logger? = null,
    private val detailedPerformanceLogging: Boolean = true,
    /**
     * Kotlin sources of local project dependencies — RESOLUTION context only, parsed beside the
     * sources and never transpiled, exactly the full build's `resolutionSources`. See
     * [com.isycat.ktox.lua.KotlinToLuaWatchSession]'s parameter of the same name.
     */
    private val resolutionSourceDirs: Collection<File> = emptyList(),
) : AutoCloseable {
    private val transpiler = KotlinToJsTranspiler(classpath, useV8 = useV8)

    /**
     * FQN → import-path index of library symbols bundled in dependency JARs, merged into every symbol
     * index so imports of those symbols resolve to the right require/import — matching the full build
     * (TranspileJsWorkAction: `projectSymbolIndex + librarySymbolIndex`). Without it the dev watcher
     * omits the import and the symbol is undefined at runtime. Read once; the classpath is fixed.
     */
    /** Compile classpath, retained to extract @KtoxLibrarySource `.js` bundled in dependency JARs. */
    private val classpathFiles: List<File> = classpath.toList()

    private val librarySymbolIndex: Map<String, String> =
        KtoxLibrarySources.readLibrarySymbolIndex(LanguageType.JS, classpathFiles)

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
     * Parse every source file, build the initial symbol index, and transpile all
     * files.  Must be called before any file-change callbacks.
     *
     * When [copyKtoxLib] is `true`, companion runtime libraries returned by
     * [KotlinToJsTranspiler.detectStdlibLibs] are also copied into [outDir].
     */
    fun initialBuild() {
        outDir.mkdirs()
        val allFiles = collectKtFiles()
        val sourcePaths = allFiles.map { it.absolutePath }.toSet()
        val resolutionFiles = collectResolutionFiles().filter { it.absolutePath !in sourcePaths }

        // Resolution context joins the cache, as the runner's parse set does.
        fileCache.clear()
        resolutionPaths.clear()
        for (f in allFiles) fileCache[f.absolutePath] = f to transpiler.parseFile(f)
        for (f in resolutionFiles) {
            fileCache[f.absolutePath] = f to transpiler.parseFile(f)
            resolutionPaths += f.absolutePath
        }

        symbolIndex = buildIndexFromCache()

        // Runner step 0/0.5 — the runtime lib itself plus companion libs the sources need.
        val runtimeLibNames = mutableSetOf<String>()
        if (copyKtoxLib) {
            copyResource("ktox-lib.js")
            val neededLibs =
                KotlinToJsTranspiler.detectStdlibLibs(fileCache.values.map { it.second }) +
                    additionalCompanionLibs
            for (lib in neededLibs) {
                runtimeLibNames += lib
                copyResource("$lib.js")
            }
        }

        // Runner step 1 — extract target-language library sources bundled in dependency JARs
        // (the lua session always did this; the js session silently didn't — dev-parity hole).
        val extractedLibraryPaths =
            KtoxLibrarySources.copyFromJars(LanguageType.JS, classpathFiles, outDir, overwrite = true)

        for (f in allFiles) transpileFile(f)

        // Runner step 5 — orphan sweep (the accuracy guarantee, identical to the full build).
        val keep = mutableSetOf<String>()
        if (copyKtoxLib) keep += "ktox-lib.js"
        keep += runtimeLibNames.map { "$it.js" }
        keep += extractedLibraryPaths
        keep += preserveOutputs
        for (f in allFiles) {
            val ktFile = fileCache[f.absolutePath]?.second ?: continue
            if (KtoxTranspileRunner.isExcludedByFileAnnotation(ktFile, excludeFileAnnotations)) continue
            keep += jsOutputRelativePath(f)
        }
        KtoxTranspileRunner.sweepStaleOutputs(outDir, "js", keep)
    }

    /**
     * Re-transpile [file] after it was modified or created.
     *
     * Only [file] is re-parsed; every other cached [KtFile] is reused verbatim.
     * A resolution source is re-parsed and re-indexed, and emits nothing.
     */
    fun onFileChanged(file: File) {
        fileCache[file.absolutePath] = file to transpiler.parseFile(file)
        symbolIndex = buildIndexFromCache()
        if (file.absolutePath in resolutionPaths) return
        transpileFile(file)
    }

    /**
     * Remove the JS output for [file] and evict it from the parse cache.
     */
    fun onFileDeleted(file: File) {
        fileCache.remove(file.absolutePath)
        symbolIndex = buildIndexFromCache()
        if (resolutionPaths.remove(file.absolutePath)) return
        val outFile = outputFileFor(file)
        if (outFile.exists() && !outFile.delete()) {
            logger?.warn("[ktox dev] JS: could not delete stale output ${outFile.absolutePath}")
        }
    }

    /** Whether [file] lies under one of this session's resolution-only source directories. */
    fun isResolutionSource(file: File): Boolean = resolutionSourceDirs.any { file.startsWith(it) }

    /**
     * Returns the output [File] that [onFileChanged] / [onFileDeleted] would write/delete for
     * the given [sourceFile].  The file may or may not exist on disk.
     */
    fun outputFileFor(sourceFile: File): File = File(outDir, jsOutputRelativePath(sourceFile))

    /** The output-relative path for [sourceFile]. */
    private fun jsOutputRelativePath(sourceFile: File): String =
        resolveRelativePath(sourceFile).removeSuffix(".kt") + ".js"

    override fun close() = transpiler.close()

    // ── Private helpers ────────────────────────────────────────────────────

    /**
     * Build the symbol index from the in-memory [fileCache], merged with [librarySymbolIndex] so that
     * imports of dependency-JAR library symbols resolve correctly — matching the full build
     * (TranspileJsWorkAction: `projectSymbolIndex + librarySymbolIndex`).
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
            // Same exclusion the full build applies (files carrying these markers are build-time data).
            if (KtoxTranspileRunner.isExcludedByFileAnnotation(ktFile, excludeFileAnnotations)) return

            val result =
                withTranspilerClassLoader(transpiler.classpathClassLoader) {
                    if (useV8) {
                        V8JsFileTranspiler(
                            ktFile,
                            skipImportPackages,
                            rootNamespace,
                            symbolIndex,
                            allParsedFiles,
                        ).transpileWithMapping()
                    } else {
                        JsFileTranspiler(
                            ktFile,
                            skipImportPackages,
                            rootNamespace,
                            symbolIndex,
                            allParsedFiles,
                        ).transpileWithMapping()
                    }
                }

            val outFile = File(outDir, relativePath.removeSuffix(".kt") + ".js")
            if (result.content.isNotBlank()) {
                outFile.parentFile?.mkdirs()
                outFile.writeText(result.content)
            } else if (outFile.exists()) {
                // The source now emits nothing - its previous output is stale.
                outFile.delete()
            }
        } catch (e: Exception) {
            logger?.warn("[ktox dev] JS: failed to transpile ${file.name}: ${e.message}")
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
        KotlinToJsWatchSession::class.java.classLoader.getResourceAsStream(name)?.use { stream ->
            File(outDir, name).outputStream().use { stream.copyTo(it) }
        }
    }
}
