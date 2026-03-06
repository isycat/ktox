package com.isycat.ktox.cpp

import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.cpp.transpiler.CppFileTranspiler
import java.io.File

class KotlinToCppTranspiler : KotlinParser() {

    fun transpile(
        sourceFile: File,
        skipIncludePackages: Set<String> = CppFileTranspiler.DEFAULT_SKIP_INCLUDE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        kotlinRelativePath: String = sourceFile.name,
        allSourceFiles: Iterable<File> = listOf(sourceFile),
    ): String {
        val parsedByPath = allSourceFiles.associate { it.path to parseFile(it) }
        val ktFile = parsedByPath[sourceFile.path] ?: parseFile(sourceFile)
        val allFiles = parsedByPath.values.toList()
        val bindingContext = buildBindingContext(allFiles)
        return CppFileTranspiler(
            ktFile,
            skipIncludePackages,
            rootNamespace,
            symbolIndex,
            kotlinRelativePath,
            allFiles,
            bindingContext,
        ).transpile()
    }

    fun transpileWithMapping(
        sourceFile: File,
        skipIncludePackages: Set<String> = CppFileTranspiler.DEFAULT_SKIP_INCLUDE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        kotlinRelativePath: String = sourceFile.name,
        allSourceFiles: Iterable<File> = listOf(sourceFile),
    ): TranspileResult {
        val parsedByPath = allSourceFiles.associate { it.path to parseFile(it) }
        val ktFile = parsedByPath[sourceFile.path] ?: parseFile(sourceFile)
        val allFiles = parsedByPath.values.toList()
        val bindingContext = buildBindingContext(allFiles)
        return CppFileTranspiler(
            ktFile,
            skipIncludePackages,
            rootNamespace,
            symbolIndex,
            kotlinRelativePath,
            allFiles,
            bindingContext,
        ).transpileWithMapping()
    }
}
