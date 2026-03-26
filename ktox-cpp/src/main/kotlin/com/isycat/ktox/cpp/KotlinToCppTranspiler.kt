package com.isycat.ktox.cpp

import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.withTranspilerClassLoader
import com.isycat.ktox.cpp.transpiler.CppFileTranspiler
import java.io.File

class KotlinToCppTranspiler(
    classpath: Iterable<File> = emptyList(),
) : KotlinParser(classpath) {
    fun transpile(
        sourceFile: File,
        skipIncludePackages: Set<String> = CppFileTranspiler.DEFAULT_SKIP_INCLUDE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        kotlinRelativePath: String = sourceFile.name,
        allSourceFiles: Iterable<File>,
    ): String =
        withTranspilerClassLoader(classpathClassLoader) {
            val parsedByPath = allSourceFiles.associate { it.path to parseFile(it) }
            val ktFile = parsedByPath[sourceFile.path] ?: parseFile(sourceFile)
            val allFiles = parsedByPath.values.toList()
            CppFileTranspiler(
                ktFile,
                skipIncludePackages,
                rootNamespace,
                symbolIndex,
                allFiles,
            ).transpile()
        }

    fun transpileWithMapping(
        sourceFile: File,
        skipIncludePackages: Set<String> = CppFileTranspiler.DEFAULT_SKIP_INCLUDE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        allSourceFiles: Iterable<File> = listOf(sourceFile),
    ): TranspileResult =
        withTranspilerClassLoader(classpathClassLoader) {
            val parsedByPath = allSourceFiles.associate { it.path to parseFile(it) }
            val ktFile = parsedByPath[sourceFile.path] ?: parseFile(sourceFile)
            val allFiles = parsedByPath.values.toList()
            CppFileTranspiler(
                ktFile,
                skipIncludePackages,
                rootNamespace,
                symbolIndex,
                allFiles,
            ).transpileWithMapping()
        }
}
