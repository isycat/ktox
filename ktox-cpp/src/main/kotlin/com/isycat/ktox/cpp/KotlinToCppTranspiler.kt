package com.isycat.ktox.cpp

import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.withTranspilerClassLoader
import com.isycat.ktox.cpp.transpiler.CppFileTranspiler
import java.io.File

class KotlinToCppTranspiler(
    classpath: Iterable<File> = emptyList(),
    /**
     * When `true` (the default), any unsupported Kotlin construct encountered during
     * transpilation throws a [com.isycat.ktox.core.KtoxUnsupportedException] with a clear
     * error message.  Set to `false` to restore the legacy `/* unsupported */` comment behaviour.
     */
    val failOnUnsupported: Boolean = true,
) : KotlinParser(classpath, KOTLIN_RUNTIME) {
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
                failOnUnsupported = failOnUnsupported,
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
                failOnUnsupported = failOnUnsupported,
            ).transpileWithMapping()
        }

    companion object {
        /**
         * What C++ takes of the standard library written in Kotlin: every function the runtime declares but the ones
         * ktox-lib.hpp answers as Kotlin does.
         */
        val KOTLIN_RUNTIME: com.isycat.ktox.core.KtoxKotlinRuntime =
            com.isycat.ktox.core.KtoxKotlinRuntime.allBut(
                setOf(
                    "Iterable.toHashSet", "Array.toHashSet", "Sequence.toHashSet", "Sequence.unzip",
                    "Sequence.mapIndexedNotNull", "Sequence.flatMapIndexed",
                    "List.foldRight", "List.reduceRight", "List.binarySearch",
                    "Map.flatMap", "MutableMap.putAll", "Map.ifEmpty", "Map.orEmpty",
                    "contentToString", "contentDeepToString",
                ),
            )
    }
}
