package com.isycat.ktox.lua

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
    private val logger: Logger? = null,
    private val detailedPerformanceLogging: Boolean = true,
) : AutoCloseable {
    private val transpiler = KotlinToLuaTranspiler(classpath)

    /**
     * Parse cache: absolute path → (original [File], parsed [KtFile]).
     * Only the entry for a changed file is replaced on each [onFileChanged] call.
     */
    private val fileCache = linkedMapOf<String, Pair<File, KtFile>>()

    /** Most recent symbol index, rebuilt from [fileCache] after every mutation. */
    private var symbolIndex: Map<String, String> = emptyMap()

    // ── Public API ─────────────────────────────────────────────────────────

    /**
     * Parse every source file, build the initial symbol index, copy runtime
     * libraries, and transpile all files.  Must be called before any file-change
     * callbacks.
     */
    fun initialBuild() {
        outDir.mkdirs()
        val allFiles = collectKtFiles()

        // Parse all files and populate the cache.
        fileCache.clear()
        for (f in allFiles) fileCache[f.absolutePath] = f to transpiler.parseFile(f)

        symbolIndex = buildIndexFromCache()

        if (copyKtoxLib) {
            copyResource("ktox-lib.lua")
            for (lib in transpiler.detectStdlibLibs(allFiles)) copyResource("$lib.lua")
        }

        for (f in allFiles) transpileFile(f)
    }

    /**
     * Re-transpile [file] after it was modified or created.
     *
     * Only [file] is re-parsed; every other cached [KtFile] is reused verbatim.
     * The symbol index is rebuilt from the cache (no disk reads for other files).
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
        val outFile = outputFileFor(file)
        if (outFile.exists() && !outFile.delete()) {
            logger?.warn("[ktox dev] Lua: could not delete stale output ${outFile.absolutePath}")
        }
    }

    /**
     * Returns the output [File] that [onFileChanged] / [onFileDeleted] would write/delete for
     * the given [sourceFile].  The file may or may not exist on disk.
     */
    fun outputFileFor(sourceFile: File): File =
        File(outDir, resolveRelativePath(sourceFile).removeSuffix(".kt") + ".lua")

    override fun close() = transpiler.close()

    // ── Private helpers ────────────────────────────────────────────────────

    /** Build the symbol index entirely from the in-memory [fileCache] — zero disk I/O. */
    private fun buildIndexFromCache(): Map<String, String> =
        transpiler.buildSymbolIndexFromParsed(
            fileCache.values.asIterable(),
            sourceDirs,
            rootNamespace,
        )

    private fun transpileFile(file: File) {
        try {
            val relativePath = resolveRelativePath(file)
            val allParsedFiles = fileCache.values.map { it.second }
            val ktFile = fileCache[file.absolutePath]?.second ?: return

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

            if (result.content.isNotBlank()) {
                val tWrite = System.currentTimeMillis()
                val outFile = File(outDir, relativePath.removeSuffix(".kt") + ".lua")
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
