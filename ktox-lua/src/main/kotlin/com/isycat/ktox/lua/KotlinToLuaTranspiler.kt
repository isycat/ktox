package com.isycat.ktox.lua

import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.withTranspilerClassLoader
import com.isycat.ktox.lua.transpiler.LuaFileTranspiler
import com.isycat.ktox.lua.transpiler.LuaVersion
import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * Entry point for transpiling Kotlin source files to Lua.
 *
 * Extends [com.isycat.ktox.core.KotlinParser] to inherit language-agnostic Kotlin parsing
 * infrastructure ([parseFile], [buildSymbolIndex], [packageOf], [close]) and
 * adds Lua-specific transpilation on top.
 */
class KotlinToLuaTranspiler(
    classpath: Iterable<File> = emptyList(),
    /**
     * When `true` (the default), any unsupported Kotlin construct encountered during
     * transpilation throws a [com.isycat.ktox.core.KtoxUnsupportedException] with a clear
     * error message.  Set to `false` to restore the legacy runtime-error-call behaviour.
     */
    val failOnUnsupported: Boolean = true,
    /**
     * Target Lua language version. Selects how integer bitwise operators are emitted:
     * [LuaVersion.LUA_5_1] (the default) uses the `bit` library (LuaJIT-safe), while
     * [LuaVersion.LUA_5_3] uses native `&`/`|`/`~`/`<<`/`>>` operators. See [LuaVersion].
     */
    val luaVersion: LuaVersion = LuaVersion.LUA_5_1,
) : KotlinParser(classpath) {
    /**
     * Transpile [sourceFile] and return the resulting Lua source as a string.
     *
     * @param skipRequirePackages import FQN prefixes that should not generate
     *   a `require()` call.  Defaults to
     *   [com.isycat.ktox.lua.transpiler.LuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES].
     * @param rootNamespace package prefix stripped from `require()` paths.
     *   Empty string (default) means no stripping.
     * @param symbolIndex project-wide map from declaration FQN to require path,
     *   built by [buildSymbolIndex].  Used to resolve function/property imports
     *   to their containing file and to deduplicate require calls.
     */
    fun transpile(
        sourceFile: File,
        skipRequirePackages: Set<String> = LuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        kotlinRelativePath: String = sourceFile.name,
        allSourceFiles: Iterable<File>,
        emitLuaLsAnnotations: Boolean = true,
    ): String =
        withTranspilerClassLoader(classpathClassLoader) {
            // Parse all files once so the same KtFile instances are used
            val allParsedFiles = allSourceFiles.map { parseFile(it) }
            val ktFile = allParsedFiles.find { it.name == sourceFile.name } ?: parseFile(sourceFile)

            LuaFileTranspiler(
                ktFile,
                skipRequirePackages,
                rootNamespace,
                symbolIndex,
                kotlinRelativePath,
                allParsedFiles,
                emitLuaLsAnnotations = emitLuaLsAnnotations,
                failOnUnsupported = failOnUnsupported,
                luaVersion = luaVersion,
            ).transpile()
        }

    /**
     * Transpile the pre-parsed [ktFile] and return the resulting Lua source as a string.
     *
     * Unlike the [File]-based overload this variant does **not** read or re-parse any
     * files — callers are expected to have already parsed every file once and to reuse
     * those [KtFile] instances across calls.
     *
     * @param allParsedFiles all [KtFile] instances in the project (pre-parsed by the caller).
     */
    fun transpile(
        ktFile: KtFile,
        skipRequirePackages: Set<String> = LuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        kotlinRelativePath: String = ktFile.name,
        allParsedFiles: Collection<KtFile>,
        emitLuaLsAnnotations: Boolean = true,
    ): String =
        withTranspilerClassLoader(classpathClassLoader) {
            LuaFileTranspiler(
                ktFile,
                skipRequirePackages,
                rootNamespace,
                symbolIndex,
                kotlinRelativePath,
                allParsedFiles.toList(),
                emitLuaLsAnnotations = emitLuaLsAnnotations,
                failOnUnsupported = failOnUnsupported,
                luaVersion = luaVersion,
            ).transpile()
        }

    /**
     * Like [transpile] but also returns the source mapping.
     *
     * @see LuaFileTranspiler.transpileWithMapping
     */
    fun transpileWithMapping(
        sourceFile: File,
        skipRequirePackages: Set<String> = LuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        kotlinRelativePath: String = sourceFile.name,
        allSourceFiles: Iterable<File>,
        emitLuaLsAnnotations: Boolean = true,
    ): TranspileResult =
        withTranspilerClassLoader(classpathClassLoader) {
            val allParsedFiles = allSourceFiles.map { parseFile(it) }
            val ktFile = allParsedFiles.find { it.name == sourceFile.name } ?: parseFile(sourceFile)

            LuaFileTranspiler(
                ktFile,
                skipRequirePackages,
                rootNamespace,
                symbolIndex,
                kotlinRelativePath,
                allParsedFiles,
                emitLuaLsAnnotations = emitLuaLsAnnotations,
                failOnUnsupported = failOnUnsupported,
                luaVersion = luaVersion,
            ).transpileWithMapping()
        }

    /**
     * Like the [File]-based [transpileWithMapping] but accepts a pre-parsed [KtFile] and
     * a pre-parsed list of all project files — **no file I/O is performed**.
     *
     * Callers that need to transpile multiple files in the same build pass should parse all
     * source files once (e.g. with [buildSymbolIndexFromParsed] or a simple loop over
     * [parseFile]) and then call this overload for each file to avoid redundant parsing.
     *
     * @param allParsedFiles all [KtFile] instances in the project (pre-parsed by the caller).
     */
    fun transpileWithMapping(
        ktFile: KtFile,
        skipRequirePackages: Set<String> = LuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        kotlinRelativePath: String = ktFile.name,
        allParsedFiles: Collection<KtFile>,
        emitLuaLsAnnotations: Boolean = true,
    ): TranspileResult =
        withTranspilerClassLoader(classpathClassLoader) {
            LuaFileTranspiler(
                ktFile,
                skipRequirePackages,
                rootNamespace,
                symbolIndex,
                kotlinRelativePath,
                allParsedFiles.toList(),
                emitLuaLsAnnotations = emitLuaLsAnnotations,
                failOnUnsupported = failOnUnsupported,
                luaVersion = luaVersion,
            ).transpileWithMapping()
        }

    /**
     * Batch transpile with a SERIAL lowering phase and a PARALLEL emission phase.
     *
     * Constructing a [LuaFileTranspiler] runs the PSI lowering, which MUTATES trees and
     * resolves ACROSS files — that never runs concurrently. Before it, every parsed
     * declaration's K1 analysis is primed so the binding trace is READ-ONLY afterwards.
     * Emission then only reads (pristine-lowered trees, the primed trace, concurrent
     * classpath caches), so files emit independently on [parallelism] workers, each with
     * the transpiler classloader and the run's symbol index pinned.
     *
     * `-Dktox.parallel=false` (or [parallelism] <= 1) keeps everything on the calling
     * thread; `-Dktox.parallel=N` forces a worker count.
     *
     * @param files (pre-parsed file, kotlin-relative path) pairs to transpile.
     * @return (kotlin-relative path, result) in the same order as [files].
     */
    fun transpileBatchWithMapping(
        files: List<Pair<KtFile, String>>,
        skipRequirePackages: Set<String> = LuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        allParsedFiles: Collection<KtFile>,
        emitLuaLsAnnotations: Boolean = true,
        parallelism: Int = defaultTranspileParallelism(),
    ): List<Pair<String, TranspileResult>> =
        withTranspilerClassLoader(classpathClassLoader) {
            val allParsedList = allParsedFiles.toList()

            // INCREMENTAL runs transpile a handful of changed files: the on-demand K1 path
            // analyzes only those files' declarations (~150ms/file) — pre-priming the WHOLE
            // module (~16s on a real project) would dwarf the build. The full prime is only
            // worth it when a large batch amortizes it AND unlocks parallel emission (which
            // NEEDS the read-only trace). Small batches run serially on demand.
            val smallBatch = files.size <= SMALL_BATCH_SERIAL_LIMIT || parallelism <= 1

            if (!smallBatch) {
                // Pre-resolve EVERY parsed declaration (resolution sources included) in ONE
                // batched analyzer pass: emission queries types across files, and only a
                // fully-primed trace is read-only. Data files (@file:KtoxDataFile) are
                // outside the analysis set and are skipped.
                val primeStarted = System.nanoTime()
                com.isycat.ktox.core.KtoxAnalysis.primeAll(allParsedList)
                com.isycat.ktox.core.KtoxTiming.log(primeStarted, "K1 prime (${allParsedList.size} files)")
            }

            // Phase 1 — SERIAL lowering (constructor side effect).
            val lowerStarted = System.nanoTime()
            val lowered =
                files.map { (ktFile, relativePath) ->
                    relativePath to
                        LuaFileTranspiler(
                            ktFile,
                            skipRequirePackages,
                            rootNamespace,
                            symbolIndex,
                            relativePath,
                            allParsedList,
                            emitLuaLsAnnotations = emitLuaLsAnnotations,
                            failOnUnsupported = failOnUnsupported,
                            luaVersion = luaVersion,
                        )
                }
            com.isycat.ktox.core.KtoxTiming.log(lowerStarted, "lowering (${files.size} files, serial)")

            // Phase 2 — emission: PARALLEL only for primed large batches (an unprimed trace
            // still takes K1 writes on demand, which is only safe single-threaded).
            val emitStarted = System.nanoTime()
            val results =
                if (smallBatch) {
                    lowered.map { (relativePath, fileTranspiler) ->
                        relativePath to transpileGuarded(relativePath) { fileTranspiler.transpileWithMapping() }
                    }
                } else {
                    // Same-content index for every file of this run — pin it on each worker.
                    val pinnedIndex = com.isycat.ktox.core.KtoxSymbolIndex.current()
                    val pool = java.util.concurrent.Executors.newFixedThreadPool(parallelism)
                    try {
                        lowered
                            .map { (relativePath, fileTranspiler) ->
                                relativePath to
                                    pool.submit<TranspileResult> {
                                        withTranspilerClassLoader(classpathClassLoader) {
                                            pinnedIndex?.let { com.isycat.ktox.core.KtoxSymbolIndex.pinToThread(it) }
                                            transpileGuarded(relativePath) { fileTranspiler.transpileWithMapping() }
                                        }
                                    }
                            }.map { (relativePath, future) ->
                                relativePath to
                                    try {
                                        future.get()
                                    } catch (e: java.util.concurrent.ExecutionException) {
                                        throw e.cause ?: e
                                    }
                            }
                    } finally {
                        pool.shutdown()
                    }
                }
            com.isycat.ktox.core.KtoxTiming.log(
                emitStarted,
                "emission (${files.size} files, ${if (smallBatch) "serial" else "$parallelism workers"})",
            )
            results
        }

    /** Failing files MUST fail the build with the file named — a silently missing output
     * makes every class in it nil at runtime with no error pointing anywhere. */
    private inline fun transpileGuarded(
        relativePath: String,
        block: () -> TranspileResult,
    ): TranspileResult =
        try {
            block()
        } catch (e: com.isycat.ktox.core.KtoxUnsupportedException) {
            throw e
        } catch (e: Exception) {
            throw RuntimeException("Failed to transpile $relativePath: ${e.message}", e)
        }

    /**
     * Scan all [sourceFiles] for imports of kotlin.math, kotlin.random, kotlin.uuid,
     * or kotlin.time and return the set of ktox_ Lua library names that are needed
     * (e.g. `"ktox_math"`, `"ktox_random"`).
     *
     * Used by [com.isycat.ktox.lua.KotlinToLuaWatchSession] to decide which companion Lua files
     * to copy into the output directory when a [File]-based source list is available.
     * For callers that have already parsed files, prefer [detectStdlibLibs(Collection<KtFile>)].
     */
    fun detectStdlibLibs(sourceFiles: Iterable<File>): Set<String> {
        val libs = mutableSetOf<String>()
        for (file in sourceFiles) {
            try {
                val ktFile = parseFile(file)
                libs.addAll(
                    // Constructing a file transpiler runs the PSI lowering, which resolves against the
                    // compile classpath — the thread-local loader must be set here like everywhere else.
                    withTranspilerClassLoader(classpathClassLoader) {
                        LuaFileTranspiler(ktFile).requiredStdlibLibs()
                    },
                )
            } catch (_: Exception) {
                // Ignore parse failures; they'll be reported during transpilation.
            }
        }
        return libs
    }

    companion object {
        private val ORIGINAL_FILE_KEY =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create<File>(
                "ORIGINAL_FILE",
            )

        /**
         * Batches at or under this size skip the whole-module K1 prime and run serially:
         * on-demand analysis of a few files costs far less than priming ~1000 declarations
         * (~16s on a real project). Incremental gradle runs pass only the CHANGED files, so
         * the everyday edit loop stays on this path.
         */
        const val SMALL_BATCH_SERIAL_LIMIT: Int = 8

        /**
         * Worker count for the parallel emission phase: `-Dktox.parallel=false` → 1
         * (fully serial, the debugging escape hatch), `-Dktox.parallel=N` → N, otherwise
         * `cores - 1` capped at 12 (emission is CPU-bound string building; the K1 oracle
         * behind it serializes on its own monitor anyway).
         */
        fun defaultTranspileParallelism(): Int {
            val prop = System.getProperty("ktox.parallel")
            return when {
                prop == "false" -> 1
                prop?.toIntOrNull() != null -> prop.toInt().coerceAtLeast(1)
                else -> (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 12)
            }
        }

        /**
         * Like [KotlinToLuaTranspiler.detectStdlibLibs] but callable without a transpiler
         * instance.  Used by [com.isycat.ktox.lua.gradle.TranspileLuaWorkAction] to pass a
         * detection lambda to [com.isycat.ktox.core.gradle.KtoxTranspileRunner].
         */
        fun detectStdlibLibs(parsedFiles: Collection<KtFile>): Set<String> {
            val libs = mutableSetOf<String>()
            for (ktFile in parsedFiles) {
                try {
                    // NOTE: constructed without a transpiler classloader (static context) — the PSI
                    // lowering inside construction resolves only source symbols here; classpath lookups
                    // miss into their own loader-scoped cache and the real transpile re-lowers properly.
                    libs.addAll(LuaFileTranspiler(ktFile).requiredStdlibLibs())
                } catch (_: Exception) {
                    // Ignore parse failures; they'll be reported during transpilation.
                }
            }
            return libs
        }

        /**
         * The base names of every ktox runtime lib shipped as a `<name>.lua` resource.
         * Whether a `ktox_require(...)` target refers to a deployable RUNTIME LIB rather than a
         * project require path: a bare `ktox_*` name whose `.lua` exists as a classpath resource.
         * Resource-existence is the source of truth, so any plugin on the worker classpath can
         * ship its own `ktox_*.lua` runtime lib without this module knowing its name.
         */
        fun isRuntimeLib(target: String): Boolean =
            target.startsWith("ktox_") &&
                !target.contains('/') &&
                KotlinToLuaTranspiler::class.java.classLoader.getResource("$target.lua") != null

        private val KTOX_REQUIRE_REGEX = Regex("""ktox_require\(\s*["']([^"']+)["']\s*\)""")

        /**
         * Scans the deployed `.lua` output under [outDir] for `ktox_require("...")` calls and
         * returns the subset of [RUNTIME_LIBS] they reference.  Unlike [detectStdlibLibs] (which
         * only sees the current module's Kotlin sources), this catches runtime libs required
         * solely by library `.lua` extracted from dependency JARs or by another module's
         * transpiled output, so [com.isycat.ktox.core.gradle.KtoxTranspileRunner] can deploy
         * the corresponding runtime lib alongside.
         */
        fun detectDeployedRuntimeLibs(outDir: File): Set<String> {
            if (!outDir.isDirectory) return emptySet()
            val found = mutableSetOf<String>()
            outDir.walkTopDown()
                .filter { it.isFile && it.extension == "lua" }
                .forEach { file ->
                    try {
                        for (match in KTOX_REQUIRE_REGEX.findAll(file.readText())) {
                            val target = match.groupValues[1]
                            if (isRuntimeLib(target)) found.add(target)
                        }
                    } catch (_: Exception) {
                        // Unreadable output file: skip; transpilation already surfaces real errors.
                    }
                }
            return found
        }

        /**
         * Scans the fully-assembled output [targetDir] for `ktox_require("ktox_*")` references and
         * copies any referenced runtime lib (`ktox_*.lua`) into [targetDir] that is not already
         * present.  Unlike the per-module runner step, this operates on the *combined* output of
         * every module, so it catches runtime libs required only by a consumed module (e.g. a
         * `:shared` `AddonInfo.lua` that uses `sequenceOf`).  Intended to be called once after the
         * final addon assembly.  Returns the set of libs deployed.
         */
        fun deployRequiredRuntimeLibs(targetDir: File): Set<String> {
            val deployed = mutableSetOf<String>()
            for (lib in detectDeployedRuntimeLibs(targetDir)) {
                val target = File(targetDir, "$lib.lua")
                if (target.exists()) continue
                KotlinToLuaTranspiler::class.java.classLoader
                    .getResourceAsStream("$lib.lua")
                    ?.use { stream ->
                        target.outputStream().use { out -> stream.copyTo(out) }
                        deployed.add(lib)
                    }
            }
            return deployed
        }
    }
}
