package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxLibrarySources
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
    private val logger: Logger? = null,
    private val detailedPerformanceLogging: Boolean = true,
) : AutoCloseable {
    private val transpiler = KotlinToJsTranspiler(classpath, useV8 = useV8)

    /**
     * FQN → import-path index of library symbols bundled in dependency JARs, merged into every symbol
     * index so imports of those symbols resolve to the right require/import — matching the full build
     * (TranspileJsWorkAction: `projectSymbolIndex + librarySymbolIndex`). Without it the dev watcher
     * omits the import and the symbol is undefined at runtime. Read once; the classpath is fixed.
     */
    private val librarySymbolIndex: Map<String, String> =
        KtoxLibrarySources.readLibrarySymbolIndex(LanguageType.JS, classpath.toList())

    /**
     * Parse cache: absolute path → (original [File], parsed [KtFile]).
     * Only the entry for a changed file is replaced on each [onFileChanged] call.
     */
    private val fileCache = linkedMapOf<String, Pair<File, KtFile>>()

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

        fileCache.clear()
        for (f in allFiles) fileCache[f.absolutePath] = f to transpiler.parseFile(f)

        symbolIndex = buildIndexFromCache()

        if (copyKtoxLib) {
            for (lib in KotlinToJsTranspiler.detectStdlibLibs(fileCache.values.map { it.second })) {
                copyResource("$lib.js")
            }
        }

        for (f in allFiles) transpileFile(f)
    }

    /**
     * Re-transpile [file] after it was modified or created.
     *
     * Only [file] is re-parsed; every other cached [KtFile] is reused verbatim.
     */
    fun onFileChanged(file: File) {
        fileCache[file.absolutePath] = file to transpiler.parseFile(file)
        symbolIndex = buildIndexFromCache()
        transpileFile(file)
    }

    /**
     * Remove the JS output for [file] and evict it from the parse cache.
     */
    fun onFileDeleted(file: File) {
        fileCache.remove(file.absolutePath)
        symbolIndex = buildIndexFromCache()
        val outFile = outputFileFor(file)
        if (outFile.exists() && !outFile.delete()) {
            logger?.warn("[ktox dev] JS: could not delete stale output ${outFile.absolutePath}")
        }
    }

    /**
     * Returns the output [File] that [onFileChanged] / [onFileDeleted] would write/delete for
     * the given [sourceFile].  The file may or may not exist on disk.
     */
    fun outputFileFor(sourceFile: File): File =
        File(outDir, resolveRelativePath(sourceFile).removeSuffix(".kt") + ".js")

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

            if (result.content.isNotBlank()) {
                val outFile = File(outDir, relativePath.removeSuffix(".kt") + ".js")
                outFile.parentFile?.mkdirs()
                outFile.writeText(result.content)
            }
        } catch (e: Exception) {
            logger?.warn("[ktox dev] JS: failed to transpile ${file.name}: ${e.message}")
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
        KotlinToJsWatchSession::class.java.classLoader.getResourceAsStream(name)?.use { stream ->
            File(outDir, name).outputStream().use { stream.copyTo(it) }
        }
    }
}
