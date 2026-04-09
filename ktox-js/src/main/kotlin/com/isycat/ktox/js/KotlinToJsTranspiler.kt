package com.isycat.ktox.js

import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.withTranspilerClassLoader
import com.isycat.ktox.js.targets.v8.V8JsFileTranspiler
import com.isycat.ktox.js.transpiler.JsFileTranspiler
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
 * @param printlnFunctionName JS function to call for Kotlin's `println`. Defaults to `console.log`.
 *        Override to `$.Msg` for Panorama targets (configured by `ktox-panorama`).
 * @param printFunctionName JS function to call for Kotlin's `print`. Defaults to `process.stdout.write`.
 */
class KotlinToJsTranspiler(
    classpath: Iterable<File> = emptyList(),
    private val useV8: Boolean = false,
    private val printlnFunctionName: String = "console.log",
    private val printFunctionName: String = "process.stdout.write",
) : KotlinParser(classpath) {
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

    private fun makeFileTranspiler(
        file: org.jetbrains.kotlin.psi.KtFile,
        skipImportPackages: Set<String>,
        rootNamespace: String,
        symbolIndex: Map<String, String>,
        allFiles: List<org.jetbrains.kotlin.psi.KtFile>,
    ): JsFileTranspiler =
        if (useV8) {
            V8JsFileTranspiler(
                file,
                skipImportPackages,
                rootNamespace,
                symbolIndex,
                allFiles,
                printlnFunctionName,
                printFunctionName,
            )
        } else {
            JsFileTranspiler(
                file,
                skipImportPackages,
                rootNamespace,
                symbolIndex,
                allFiles,
                printlnFunctionName,
                printFunctionName,
            )
        }

    /**
     * Scans [parsedFiles] and returns the set of JS companion library names needed at
     * runtime by the transpiled code.
     *
     * Currently the only companion lib is `ktox_sequence` (for `.asSequence()` / sequence
     * constructors).  This mirrors the Lua [com.isycat.ktox.lua.KotlinToLuaTranspiler.detectStdlibLibs]
     * approach; callers should copy the corresponding `.js` resource file to the output directory
     * when [com.isycat.ktox.core.gradle.KtoxTranspileRunner.Params.copyKtoxLib] is `true`.
     */
    fun detectStdlibLibs(parsedFiles: Collection<org.jetbrains.kotlin.psi.KtFile>): Set<String> {
        val libs = mutableSetOf<String>()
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
