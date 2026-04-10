package com.isycat.ktox.lua

import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.withTranspilerClassLoader
import com.isycat.ktox.lua.transpiler.LuaFileTranspiler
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
            ).transpileWithMapping()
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
                libs.addAll(LuaFileTranspiler(ktFile).requiredStdlibLibs())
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
         * Like [KotlinToLuaTranspiler.detectStdlibLibs] but callable without a transpiler
         * instance.  Used by [com.isycat.ktox.lua.gradle.TranspileLuaWorkAction] to pass a
         * detection lambda to [com.isycat.ktox.core.gradle.KtoxTranspileRunner].
         */
        fun detectStdlibLibs(parsedFiles: Collection<KtFile>): Set<String> {
            val libs = mutableSetOf<String>()
            for (ktFile in parsedFiles) {
                try {
                    libs.addAll(LuaFileTranspiler(ktFile).requiredStdlibLibs())
                } catch (_: Exception) {
                    // Ignore parse failures; they'll be reported during transpilation.
                }
            }
            return libs
        }
    }
}
