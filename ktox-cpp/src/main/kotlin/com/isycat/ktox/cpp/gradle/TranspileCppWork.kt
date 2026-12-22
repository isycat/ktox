package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.core.KtoxUnsupportedException
import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import com.isycat.ktox.core.gradle.KtoxTranspileWork
import com.isycat.ktox.core.gradle.toRunnerParams
import com.isycat.ktox.cpp.KotlinToCppTranspiler
import java.io.File

/**
 * Performs one Kotlin-to-C++ transpilation, in a loader whose classpath
 * [com.isycat.ktox.core.gradle.KtoxPluginSupport.wireWorkerClasspath] assembled: the ktox plugin JARs and
 * `kotlin-compiler-embeddable`, which the plugin's own class loader does not have. [TranspileCppWorkAction] is what
 * Gradle runs, and names this class there.
 *
 * ## Pipeline
 * This work delegates the common steps (JAR extraction, `@KtoxLibrarySource`
 * handling, descriptor generation) to [KtoxTranspileRunner.run] and supplies a
 * C++-specific lambda that drives [KotlinToCppTranspiler].
 */
class TranspileCppWork : KtoxTranspileWork<TranspileCppWorkParameters> {
    override fun execute(parameters: TranspileCppWorkParameters) {
        val p = parameters
        val sourceDirs = p.sourceDirectories.files
        val outDir = p.outputDirectory.get().asFile
        val rootPkg = p.rootNamespace.get()
        val skipPackages = p.skipIncludePackages.get()

        // Delegate the common pipeline (step 0: ktox-lib.hpp copy, step 1: JAR
        // extraction, step 2: @KtoxLibrarySource handling, step 2.5: stale-file
        // deletion, step 2.6: includePackages filter, step 4: descriptor generation)
        // to KtoxTranspileRunner.  This work provides step 3 (C++-specific
        // transpilation) via the lambda.  toRunnerParams() converts the Gradle-managed
        // WorkParameters into the plain Params struct used by the runner.
        KtoxTranspileRunner.run(p.toRunnerParams()) { parsedFiles, filesToProcess ->
            if (filesToProcess.isEmpty()) return@run

            val allKtFiles = parsedFiles.keys.toList()
            val transpiler = KotlinToCppTranspiler(p.classpath.files, failOnUnsupported = p.failOnUnsupported.get())
            transpiler.use {
                // Build the symbol index from ALL source files so that cross-file
                // include paths remain correct even during incremental rebuilds.
                // Merge the library symbol index so that library imports resolve to the
                // correct path even when the file name differs from the FQN default.
                val projectSymbolIndex = transpiler.buildSymbolIndex(allKtFiles, sourceDirs, rootPkg)
                val librarySymbolIndex = KtoxLibrarySources.readLibrarySymbolIndex(
                    LanguageType(p.languageId.get()),
                    p.classpath.files,
                )
                val symbolIndex = projectSymbolIndex + librarySymbolIndex
                // filesToProcess is already filtered by includePackages (step 2.6 in runner)
                filesToProcess.forEach { ktFile ->
                    try {
                        val relativePath = KtoxTranspileTask.resolveRelativePath(ktFile, sourceDirs, rootPkg)
                        val result =
                            transpiler.transpileWithMapping(
                                ktFile,
                                skipPackages,
                                rootPkg,
                                symbolIndex,
                                allKtFiles,
                            )
                        if (result.content.isNotBlank()) {
                            val hppRelative = relativePath.removeSuffix(".kt") + ".hpp"
                            val outFile = File(outDir, hppRelative)
                            outFile.parentFile?.mkdirs()
                            outFile.writeText(result.content)
                        }
                    } catch (e: KtoxUnsupportedException) {
                        throw e
                    } catch (e: Exception) {
                        // A file that fails to transpile MUST fail the build: warning and continuing
                        // deploys an output with the file silently MISSING - every class in it is
                        // nil at runtime with no error pointing here.
                        throw RuntimeException("Failed to transpile ${ktFile.absolutePath}: ${e.message}", e)
                    }
                }
            }
        }
    }
}
