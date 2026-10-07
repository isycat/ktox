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
    /** What this transpiler takes of the runtime written in Kotlin: [KOTLIN_RUNTIME], save for the runtime's own build. */
    kotlinRuntime: com.isycat.ktox.core.KtoxKotlinRuntime = KOTLIN_RUNTIME,
) : KotlinParser(classpath, kotlinRuntime) {
    /**
     * Where each declaration of the runtime library is required from ([com.isycat.ktox.core.KtoxKotlinRuntime.libraryRoots]):
     * the symbol index its build wrote, beneath every index a caller hands in.
     */
    private val runtimeSymbolIndex: Map<String, String> by lazy {
        com.isycat.ktox.core.KtoxLibrarySources.readLibrarySymbolIndex(
            com.isycat.ktox.core.LanguageType.LUA,
            this.kotlinRuntime.libraryRoots,
        )
    }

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
                runtimeSymbolIndex + symbolIndex,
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
                runtimeSymbolIndex + symbolIndex,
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
                runtimeSymbolIndex + symbolIndex,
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
                runtimeSymbolIndex + symbolIndex,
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
            com.isycat.ktox.core.KtoxBatch.transpileBatch(
                files = files,
                allParsedFiles = allParsedList,
                classpathClassLoader = classpathClassLoader,
                parallelism = parallelism,
                construct = { ktFile, relativePath ->
                    LuaFileTranspiler(
                        ktFile,
                        skipRequirePackages,
                        rootNamespace,
                        runtimeSymbolIndex + symbolIndex,
                        relativePath,
                        allParsedList,
                        emitLuaLsAnnotations = emitLuaLsAnnotations,
                        failOnUnsupported = failOnUnsupported,
                        luaVersion = luaVersion,
                    )
                },
                emit = { fileTranspiler -> fileTranspiler.transpileWithMapping() },
            )
        }

    /**
     * Scan all [sourceFiles] for imports of kotlin.math, kotlin.random,
     * or kotlin.time and return the set of ktox_ Lua library names that are needed
     * (e.g. `"ktox_math"`, `"ktox_random"`).
     *
     * Used by [com.isycat.ktox.lua.KotlinToLuaWatchSession] to decide which companion Lua files
     * to copy into the output directory when a [File]-based source list is available.
     * For callers that have already parsed files, prefer [detectStdlibLibs(Collection<KtFile>)].
     */
    fun detectStdlibLibs(sourceFiles: Iterable<File>): Set<String> =
        // NOT under the transpiler classloader: construction under it LOWERS the tree, alone and with
        // nothing else in view, and [parseFile] hands that same lowered tree to the real transpile,
        // which never lowers a tree twice.
        detectStdlibLibs(sourceFiles.mapNotNull { file -> runCatching { parseFile(file) }.getOrNull() })

    companion object {
        /**
         * What lua takes of the standard library written in Kotlin: every function the runtime declares but the ones
         * ktox-lib.lua answers as Kotlin does, which stay the library's (one pass over the elements, where the
         * Kotlin would add to a set an element at a time).
         */
        val KOTLIN_RUNTIME: com.isycat.ktox.core.KtoxKotlinRuntime by lazy {
            KOTLIN_RUNTIME_FUNCTIONS.withLibrary(
                com.isycat.ktox.core.KtoxKotlinRuntime.rootOf(RUNTIME_LIBRARY_OUTPUT, KotlinToLuaTranspiler::class.java.classLoader),
            )
        }

        /** A file of lua's transpiled runtime library, by which the library's output is found. */
        private const val RUNTIME_LIBRARY_OUTPUT = "com/isycat/ktox/runtime/KtoxSequences.lua"

        /**
         * Every module of lua's transpiled runtime library, by the path a `ktox_require` names it with, and its lua -
         * what a build deploys beside a program, for whatever runs a program's lua without a build (a test harness).
         */
        val runtimeLibraryModules: Map<String, String> by lazy {
            val loader = KotlinToLuaTranspiler::class.java.classLoader
            val descriptor =
                loader.getResource(com.isycat.ktox.core.KtoxLibrarySources.descriptorResourcePath(com.isycat.ktox.core.LanguageType.LUA))
                    ?: return@lazy emptyMap()
            val listing = java.util.Properties().apply { descriptor.openStream().use { load(it) } }
            listing.stringPropertyNames().sorted().associate { output ->
                val text = checkNotNull(loader.getResource(listing.getProperty(output))) { "ktox: $output is missing" }.readText()
                output.removeSuffix(".lua") to text
            }
        }

        /**
         * What lua takes of the runtime's functions without its library: what the library's own build
         * ([LuaRuntimeLibraryBuild]) transpiles with, as the library's output does not exist before it.
         */
        // Lazily: the transpiler class loads without the compiler (a task that only asks it which runtime libs an output
        // deploys must not need one), and KtoxKotlinRuntime's keys are the compiler's.
        val KOTLIN_RUNTIME_FUNCTIONS: com.isycat.ktox.core.KtoxKotlinRuntime by lazy {
            com.isycat.ktox.core.KtoxKotlinRuntime.allBut(
                    setOf(
                        "Iterable.toHashSet", "Array.toHashSet",
                        "Iterable.requireNoNulls", "List.requireNoNulls",
                        "Iterable.firstNotNullOf", "Iterable.firstNotNullOfOrNull",
                        "Iterable.maxOfWith", "Iterable.maxOfWithOrNull", "Iterable.minOfWith", "Iterable.minOfWithOrNull",
                        "contentToString", "contentDeepToString",
                        "List.foldRight", "List.foldRightIndexed", "List.reduceRight", "List.reduceRightIndexed",
                        "List.reduceRightOrNull", "List.reduceRightIndexedOrNull",
                        // Answered by ktox-lib as Kotlin does, and so kept: the runtime writes them for a target that has none.
                        "filterNot", "maxBy", "minBy", "reduceOrNull", "reduceIndexedOrNull", "runningFoldIndexed", "scanIndexed",
                        "runningReduceIndexed", "dropLast", "dropLastWhile", "takeLastWhile", "slice", "concatToString", "toMutableMap",
                        "C.onEach", "C.onEachIndexed", "find", "findLast", "CharSequence.foldRightIndexed", "Array.reduceRightOrNull",
                        "Array.reduceRightIndexed", "Array.reduceRightIndexedOrNull", "Array.foldRightIndexed",
                        // A String's own functions, which ktox-lib answers: the runtime writes them for a target that does not.
                        "startsWith", "endsWith", "indexOf", "lastIndexOf", "contains", "indexOfAny", "lastIndexOfAny", "compareTo",
                        "replace", "split", "substringBeforeLast", "substringAfterLast", "trim", "trimStart", "trimEnd", "toBoolean",
                        "toBooleanStrict", "toBooleanStrictOrNull", "toByteOrNull", "toShortOrNull",
                        "toDouble", "toDoubleOrNull", "toFloat", "toFloatOrNull", "digitToChar", "zip",
                        "replaceRange", "removeRange", "prependIndent", "replaceIndent", "replaceIndentByMargin", "findAnyOf",
                        "findLastAnyOf", "regionMatches", "equals", "replaceFirst", "replaceAfter", "replaceAfterLast", "replaceBefore",
                        "replaceBeforeLast", "commonSuffixWith", "removeSurrounding", "lines", "lineSequence", "mod",
                    ),
                )
        }

        /** See [com.isycat.ktox.core.KtoxBatch.SMALL_BATCH_SERIAL_LIMIT]. */
        const val SMALL_BATCH_SERIAL_LIMIT: Int = com.isycat.ktox.core.KtoxBatch.SMALL_BATCH_SERIAL_LIMIT

        /** See [com.isycat.ktox.core.KtoxBatch.defaultTranspileParallelism]. */
        fun defaultTranspileParallelism(): Int = com.isycat.ktox.core.KtoxBatch.defaultTranspileParallelism()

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
