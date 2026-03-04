package com.isycat.ktox.lua

import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.lua.transpiler.LuaFileTranspiler
import java.io.File

/**
 * Entry point for transpiling Kotlin source files to Lua.
 *
 * Extends [com.isycat.ktox.core.KotlinParser] to inherit language-agnostic Kotlin parsing
 * infrastructure ([parseFile], [buildSymbolIndex], [packageOf], [close]) and
 * adds Lua-specific transpilation on top.
 */
class KotlinToLuaTranspiler : KotlinParser() {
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
        allSourceFiles: Iterable<File> = listOf(sourceFile),
    ): String {
        // Parse all files once so the same KtFile instances are used for both the
        // BindingContext analysis and the transpilation pass.
        val parsedByPath = allSourceFiles.associate { it.path to parseFile(it) }
        val ktFile = parsedByPath[sourceFile.path] ?: parseFile(sourceFile)
        val allFiles = parsedByPath.values.toList()
        val bindingContext = buildBindingContext(allFiles)
        return LuaFileTranspiler(
            ktFile,
            skipRequirePackages,
            rootNamespace,
            symbolIndex,
            kotlinRelativePath,
            allFiles,
            bindingContext,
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
        allSourceFiles: Iterable<File> = listOf(sourceFile),
    ): TranspileResult {
        val parsedByPath = allSourceFiles.associate { it.path to parseFile(it) }
        val ktFile = parsedByPath[sourceFile.path] ?: parseFile(sourceFile)
        val allFiles = parsedByPath.values.toList()
        val bindingContext = buildBindingContext(allFiles)
        return LuaFileTranspiler(
            ktFile,
            skipRequirePackages,
            rootNamespace,
            symbolIndex,
            kotlinRelativePath,
            allFiles,
            bindingContext,
        ).transpileWithMapping()
    }

    /**
     * Scan all [sourceFiles] for imports of kotlin.math, kotlin.random, kotlin.uuid,
     * or kotlin.time and return the set of ktox_ Lua library names that are needed
     * (e.g. `"ktox_math"`, `"ktox_random"`).
     *
     * Used by [com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask] to decide which companion Lua files to copy
     * into the output directory.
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
}
