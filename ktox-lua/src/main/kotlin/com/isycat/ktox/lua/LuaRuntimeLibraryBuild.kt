package com.isycat.ktox.lua

import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.lua.gradle.LuaTranspileStep
import java.io.File

/**
 * Transpiles ktox's runtime library (the `ktox-runtime` module's Kotlin) to lua, as a ktox library: its lua beside the
 * records a library carries (`META-INF/ktox-lua-library.properties` and the symbol index). ktox-lua's build runs it and
 * ships what it writes in its own jar, which every lua transpile deploys and requires from as it does any library's
 * ([com.isycat.ktox.core.KtoxKotlinRuntime.libraryRoots]).
 *
 * Arguments: the library's source directory, the directory the library is written to, a scratch directory.
 */
object LuaRuntimeLibraryBuild {
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size == 3) { "usage: LuaRuntimeLibraryBuild <sources> <library> <scratch>" }
        val sources = File(args[0])
        val library = File(args[1])
        val scratch = File(args[2])
        library.deleteRecursively()
        scratch.deleteRecursively()
        // The library is transpiled against the standard library alone, as a program of its own.
        val classpath =
            System
                .getProperty("java.class.path")
                .split(File.pathSeparator)
                .map(::File)
                .filter { it.isFile && it.extension == "jar" && it.name.startsWith("kotlin-stdlib") }
                .toSet()
        check(classpath.isNotEmpty()) { "ktox: no kotlin-stdlib jar on the runtime library build's classpath" }
        val runtime = KotlinToLuaTranspiler.KOTLIN_RUNTIME_FUNCTIONS
        val outDir = File(scratch, "out")
        KtoxTranspileRunner.run(
            KtoxTranspileRunner.Params(
                allSourceFiles = sources.walkTopDown().filter { it.isFile && it.extension == "kt" }.toSet(),
                changedFiles = emptySet(),
                removedFiles = emptySet(),
                incremental = false,
                classpath = classpath,
                sourceDirs = setOf(sources),
                outDir = outDir,
                libResDir = library,
                rootNamespace = "",
                includePackages = emptyList(),
                copyKtoxLib = false,
                languageId = "lua",
                outputFileExtension = "lua",
                temporaryDir = File(scratch, "tmp"),
                treatAllAsLibrarySource = true,
                kotlinRuntime = runtime,
            ),
        ) { parsedFiles, filesToProcess ->
            val transpiler = KotlinToLuaTranspiler(classpath, kotlinRuntime = runtime)
            try {
                LuaTranspileStep.run(
                    transpiler,
                    parsedFiles,
                    filesToProcess,
                    incremental = false,
                    LuaTranspileStep.Options(
                        sourceDirs = setOf(sources),
                        outDir = outDir,
                        rootNamespace = "",
                        skipRequirePackages = com.isycat.ktox.lua.transpiler.LuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES,
                        classpath = classpath,
                        emitLuaLsAnnotations = true,
                        writeMappingsYaml = false,
                    ),
                )
            } finally {
                transpiler.close()
            }
        }
        check(File(library, "com/isycat/ktox/runtime/KtoxSequences.lua").isFile) { "ktox: the runtime library emitted no lua" }
        scratch.deleteRecursively()
    }
}
