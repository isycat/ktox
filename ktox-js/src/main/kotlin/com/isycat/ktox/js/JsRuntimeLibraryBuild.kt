package com.isycat.ktox.js

import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.js.gradle.JsTranspileStep
import java.io.File

/**
 * Transpiles ktox's runtime library (the `ktox-runtime` module's Kotlin) to JS, as a ktox library: its JS beside the
 * records a library carries (`META-INF/ktox-js-library.properties` and the symbol index). ktox-js's build runs it and
 * ships what it writes in its own jar, which every JS transpile deploys as it does any library's
 * ([com.isycat.ktox.core.KtoxKotlinRuntime.libraryRoots]).
 *
 * The library is written as scripts, every declaration a global, which is how Panorama loads a program's JS and how a
 * module reaches the runtime's helpers (ktox_lib.js publishes its own the same way).
 *
 * Arguments: the library's source directory, the directory the library is written to, a scratch directory.
 */
object JsRuntimeLibraryBuild {
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size == 3) { "usage: JsRuntimeLibraryBuild <sources> <library> <scratch>" }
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
        val runtime = KotlinToJsTranspiler.KOTLIN_RUNTIME_FUNCTIONS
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
                languageId = "js",
                outputFileExtension = "js",
                temporaryDir = File(scratch, "tmp"),
                treatAllAsLibrarySource = true,
                kotlinRuntime = runtime,
            ),
        ) { parsedFiles, filesToProcess ->
            val transpiler = KotlinToJsTranspiler(classpath, useV8 = true, kotlinRuntime = runtime)
            try {
                JsTranspileStep.run(
                    transpiler,
                    parsedFiles,
                    filesToProcess,
                    JsTranspileStep.Options(
                        sourceDirs = setOf(sources),
                        outDir = outDir,
                        rootNamespace = "",
                        skipImportPackages = emptySet(),
                        classpath = classpath,
                    ),
                )
            } finally {
                transpiler.close()
            }
        }
        check(File(library, "com/isycat/ktox/runtime/KtoxSequences.js").isFile) { "ktox: the runtime library emitted no JS" }
        scratch.deleteRecursively()
    }
}
