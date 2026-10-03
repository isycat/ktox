package com.isycat.ktox.js

import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.withTranspilerClassLoader
import com.isycat.ktox.js.targets.v8.V8JsFileTranspiler
import com.isycat.ktox.js.transpiler.JsFileTranspiler
import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * Entry point for transpiling Kotlin source files to JavaScript.
 *
 * Extends [com.isycat.ktox.core.KotlinParser] to inherit language-agnostic Kotlin parsing
 * infrastructure ([parseFile], [buildSymbolIndex], [packageOf], [close]) and adds
 * JavaScript-specific transpilation on top.
 *
 * @param classpath Classpath used for Kotlin compilation / annotation resolution.
 * @param useV8 When `true`, uses [V8JsFileTranspiler] (inline scripts, no module system).
 *              When `false` (default), uses [JsFileTranspiler] (ESModules output).
 * @param envConfig JS environment configuration: print functions, optional chaining, etc.
 *        Defaults to [JsEnvConfig] which targets standard modern JS.
 *        Pass a customised config (from a consumer plugin) to tailor behaviour for
 *        specific runtime environments.
 */
class KotlinToJsTranspiler(
    classpath: Iterable<File> = emptyList(),
    private val useV8: Boolean = false,
    private val envConfig: JsEnvConfig = JsEnvConfig(),
    /**
     * When `true` (the default), any unsupported Kotlin construct encountered during
     * transpilation throws a [com.isycat.ktox.core.KtoxUnsupportedException] with a clear
     * error message.  Set to `false` to restore the legacy `/* unsupported */` comment behaviour.
     */
    val failOnUnsupported: Boolean = true,
) : KotlinParser(classpath, KOTLIN_RUNTIME) {
    /**
     * Transpile [sourceFile] and return the resulting JavaScript source as a string.
     *
     * @param skipImportPackages import FQN prefixes that should not generate an import statement.
     * @param rootNamespace package prefix stripped from import/output paths.
     * @param symbolIndex project-wide map from declaration FQN to relative module path.
     * @param allSourceFiles all source files in the project (for cross-file symbol resolution).
     */
    fun transpile(
        sourceFile: File,
        skipImportPackages: Set<String> = emptySet(),
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        allSourceFiles: Iterable<File>,
    ): String =
        withTranspilerClassLoader(classpathClassLoader) {
            val parsedByPath = allSourceFiles.associate { it.path to parseFile(it) }
            val ktFile = parsedByPath[sourceFile.path] ?: parseFile(sourceFile)
            val allFiles = parsedByPath.values.toList()
            makeFileTranspiler(ktFile, skipImportPackages, rootNamespace, symbolIndex, allFiles).transpile()
        }

    /**
     * Like [transpile] but also returns the source mapping.
     */
    fun transpileWithMapping(
        sourceFile: File,
        skipImportPackages: Set<String> = emptySet(),
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        allSourceFiles: Iterable<File> = listOf(sourceFile),
    ): TranspileResult =
        withTranspilerClassLoader(classpathClassLoader) {
            val parsedByPath = allSourceFiles.associate { it.path to parseFile(it) }
            val ktFile = parsedByPath[sourceFile.path] ?: parseFile(sourceFile)
            val allFiles = parsedByPath.values.toList()
            makeFileTranspiler(ktFile, skipImportPackages, rootNamespace, symbolIndex, allFiles)
                .transpileWithMapping()
        }

    /**
     * Like [transpileWithMapping] but accepts pre-parsed [KtFile] instances.
     * Used by [com.isycat.ktox.js.gradle.TranspileJsWorkAction] to avoid reparsing
     * files already parsed by [com.isycat.ktox.core.gradle.KtoxTranspileRunner].
     */
    fun transpileWithMapping(
        ktFile: KtFile,
        skipImportPackages: Set<String>,
        rootNamespace: String,
        symbolIndex: Map<String, String>,
        allFiles: List<KtFile>,
    ): TranspileResult =
        withTranspilerClassLoader(classpathClassLoader) {
            makeFileTranspiler(ktFile, skipImportPackages, rootNamespace, symbolIndex, allFiles)
                .transpileWithMapping()
        }

    /**
     * Batch transpile with a SERIAL lowering phase and a PARALLEL emission phase —
     * the JS face of [com.isycat.ktox.core.KtoxBatch.transpileBatch] (same structure as
     * [com.isycat.ktox.lua.KotlinToLuaTranspiler.transpileBatchWithMapping]): K1 prime,
     * serial construction (lowering mutates PSI), then read-only emission on N workers.
     * The panorama V8 transpile ran fully serial before this — the module's whole-batch
     * wall clock is the point.
     *
     * @param files (pre-parsed file, kotlin-relative path) pairs to transpile.
     * @return (kotlin-relative path, result) in the same order as [files].
     */
    fun transpileBatchWithMapping(
        files: List<Pair<KtFile, String>>,
        skipImportPackages: Set<String> = emptySet(),
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        allParsedFiles: Collection<KtFile>,
        parallelism: Int = com.isycat.ktox.core.KtoxBatch.defaultTranspileParallelism(),
    ): List<Pair<String, TranspileResult>> =
        withTranspilerClassLoader(classpathClassLoader) {
            val allParsedList = allParsedFiles.toList()
            com.isycat.ktox.core.KtoxBatch.transpileBatch(
                files = files,
                allParsedFiles = allParsedList,
                classpathClassLoader = classpathClassLoader,
                parallelism = parallelism,
                construct = { ktFile, _ ->
                    makeFileTranspiler(ktFile, skipImportPackages, rootNamespace, symbolIndex, allParsedList)
                },
                emit = { fileTranspiler -> fileTranspiler.transpileWithMapping() },
            )
        }

    private fun makeFileTranspiler(
        file: KtFile,
        skipImportPackages: Set<String>,
        rootNamespace: String,
        symbolIndex: Map<String, String>,
        allFiles: List<KtFile>,
    ): JsFileTranspiler =
        if (useV8) {
            V8JsFileTranspiler(file, skipImportPackages, rootNamespace, symbolIndex, allFiles, envConfig, failOnUnsupported)
        } else {
            JsFileTranspiler(file, skipImportPackages, rootNamespace, symbolIndex, allFiles, envConfig, failOnUnsupported)
        }

    companion object {
        /**
         * What JS takes of the standard library written in Kotlin: every function the runtime declares but the ones
         * this target answers as Kotlin does with what JS has itself.
         */
        val KOTLIN_RUNTIME: com.isycat.ktox.core.KtoxKotlinRuntime =
            com.isycat.ktox.core.KtoxKotlinRuntime.allBut(
                setOf(
                    "M.onEach", "M.onEachIndexed", "Map.ifEmpty", "Map.orEmpty", "MutableMap.putAll",
                    "contentToString", "contentDeepToString",
                    "List.foldRight", "List.foldRightIndexed", "List.reduceRight", "List.reduceRightIndexed",
                    "List.reduceRightOrNull", "List.reduceRightIndexedOrNull",
                    "List.binarySearch",
                    // Answered by ktox_lib.js as Kotlin does, and so kept: the runtime writes them for a target that has none.
                    "filterNot", "maxBy", "minBy", "reduceOrNull", "reduceIndexedOrNull", "runningFoldIndexed", "scanIndexed",
                    "runningReduceIndexed", "dropLast", "dropLastWhile", "takeLastWhile", "slice", "concatToString", "toMutableMap",
                    "C.onEach", "C.onEachIndexed", "find", "findLast", "CharSequence.foldRightIndexed", "Array.reduceRightOrNull",
                    // A String's own functions, which ktox_lib.js answers: the runtime writes them for a target that does not.
                    "startsWith", "endsWith", "indexOf", "lastIndexOf", "contains", "indexOfAny", "lastIndexOfAny", "compareTo",
                    "replace", "split", "substringBeforeLast", "substringAfterLast", "trim", "trimStart", "trimEnd", "toBoolean",
                    "toBooleanStrict", "toBooleanStrictOrNull", "toByteOrNull", "toShortOrNull", "digitToChar", "zip",
                    "replaceRange", "removeRange", "prependIndent", "replaceIndent", "replaceIndentByMargin", "findAnyOf",
                    "findLastAnyOf", "regionMatches", "equals", "replaceFirst", "replaceAfter", "replaceAfterLast", "replaceBefore",
                    "replaceBeforeLast", "commonSuffixWith", "removeSurrounding", "lines", "lineSequence", "mod",
                ),
            )

        /** The ktox-js runtime, shipped beside the emitted output for every target. */
        const val RUNTIME_LIB = "ktox_lib"

        /**
         * Scans [parsedFiles] and returns the set of JS companion library names needed at
         * runtime by the transpiled code.  Does not require a transpiler instance.
         *
         * Only source-driven libs are returned here (e.g. `ktox_sequence` when the source
         * uses `.asSequence()`).  Environment-specific companion libs
         * are injected by the consuming plugin via
         * [com.isycat.ktox.js.gradle.TranspileKotlinToJsTask.additionalCompanionLibs] and are
         * never added unconditionally here.
         */
        fun detectStdlibLibs(parsedFiles: Collection<KtFile>): Set<String> {
            // The runtime itself, unconditionally — the emitters render a `ktox_*` helper from
            // dozens of paths and no source-text predicate can keep up with them, which is the
            // drift `usesSequenceRuntime` exists to avoid one library over. ktox-lua ships its
            // lib the same way, with an unconditional require in every emitted file.
            val libs = mutableSetOf(RUNTIME_LIB)
            for (ktFile in parsedFiles) {
                val text = ktFile.text
                if (text.contains(".asSequence()") ||
                    text.contains("sequenceOf(") ||
                    text.contains("emptySequence") ||
                    text.contains("generateSequence(")
                ) {
                    libs.add("ktox_sequence")
                }
            }
            return libs
        }
    }
}
