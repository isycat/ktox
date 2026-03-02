package com.isycat.ktox.lua

import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.lua.transpiler.KtToLuaFileTranspiler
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
     * @param classMode controls how Kotlin classes are lowered to Lua.
     *   Defaults to [LuaClassMode.LUA_METATABLE].
     * @param skipRequirePackages import FQN prefixes that should not generate
     *   a `require()` call.  Defaults to
     *   [com.isycat.ktox.lua.transpiler.KtToLuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES].
     * @param rootNamespace package prefix stripped from `require()` paths.
     *   Empty string (default) means no stripping.
     * @param symbolIndex project-wide map from declaration FQN to require path,
     *   built by [buildSymbolIndex].  Used to resolve function/property imports
     *   to their containing file and to deduplicate require calls.
     */
    fun transpile(
        sourceFile: File,
        skipRequirePackages: Set<String> = KtToLuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        kotlinRelativePath: String = sourceFile.name,
        allSourceFiles: Iterable<File> = listOf(sourceFile)
    ): String {
        val ktFile = parseFile(sourceFile)
        val allFiles = allSourceFiles.map { parseFile(it) }
        return KtToLuaFileTranspiler(
            ktFile,
            skipRequirePackages,
            rootNamespace,
            symbolIndex,
            kotlinRelativePath,
            allFiles
        ).transpile()
    }

    /**
     * Like [transpile] but also returns the source mapping.
     *
     * @see KtToLuaFileTranspiler.transpileWithMapping
     */
    fun transpileWithMapping(
        sourceFile: File,
        skipRequirePackages: Set<String> = KtToLuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        kotlinRelativePath: String = sourceFile.name,
        allSourceFiles: Iterable<File> = listOf(sourceFile)
    ): TranspileResult {
        val ktFile = parseFile(sourceFile)
        val allFiles = allSourceFiles.map { parseFile(it) }
        return KtToLuaFileTranspiler(
            ktFile,
            skipRequirePackages,
            rootNamespace,
            symbolIndex,
            kotlinRelativePath,
            allFiles
        )
            .transpileWithMapping()
    }

    /**
     * Scan all [sourceFiles] for imports of kotlin.math, kotlin.random, kotlin.uuid,
     * or kotlin.time and return the set of ktox_ Lua library names that are needed
     * (e.g. `"ktox_math"`, `"ktox_random"`).
     *
     * Used by [TranspileKotlinToLuaTask] to decide which companion Lua files to copy
     * into the output directory.
     */
    fun detectStdlibLibs(sourceFiles: Iterable<File>): Set<String> {
        val libs = mutableSetOf<String>()
        for (file in sourceFiles) {
            try {
                val ktFile = parseFile(file)
                libs.addAll(KtToLuaFileTranspiler(ktFile).requiredStdlibLibs())
            } catch (_: Exception) {
                // Ignore parse failures; they'll be reported during transpilation.
            }
        }
        return libs
    }
}
