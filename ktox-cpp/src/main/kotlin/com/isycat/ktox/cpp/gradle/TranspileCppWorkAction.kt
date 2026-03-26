package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import com.isycat.ktox.cpp.KotlinToCppTranspiler
import org.gradle.api.logging.Logging
import org.gradle.workers.WorkAction
import java.io.File

/**
 * Classloader-isolated worker that performs Kotlin-to-C++ transpilation.
 *
 * ## Classloader isolation
 * This class runs inside a Gradle worker process whose classpath is assembled
 * by [KtoxPluginSupport.wireWorkerClasspath].  That classpath contains:
 * - **ktox plugin JARs** (obtained via classloader reflection at plugin-apply time)
 * - **`kotlin-compiler-embeddable`** (resolved via a detached Gradle configuration)
 *
 * Because KCE is only on the *worker's* classpath — never on the plugin's build
 * classpath — the Kotlin Gradle Plugin's "duplicate artifact" warning is
 * eliminated.  At the same time, PSI parsing works correctly because KCE is
 * present in the worker's classloader at task-execution time.
 *
 * ## Pipeline
 * This action delegates the common steps (JAR extraction, `@KtoxLibrarySource`
 * handling, descriptor generation) to [KtoxTranspileRunner.run] and supplies a
 * C++-specific lambda that drives [KotlinToCppTranspiler].
 */
abstract class TranspileCppWorkAction : WorkAction<TranspileCppWorkParameters> {
    private val logger = Logging.getLogger(TranspileCppWorkAction::class.java)

    override fun execute() {
        val p = parameters
        val sourceDirs = p.sourceDirectories.files
        val outDir = p.outputDirectory.get().asFile
        val rootPkg = p.rootNamespace.get()
        val packageFilter = p.includePackages.get()
        val skipPackages = p.skipIncludePackages.get()

        // Copy ktox-lib.hpp unconditionally — it is always needed and is small.
        // Uses the worker's classloader so the resource is loaded from the ktox
        // plugin JARs on the worker's isolated classpath.
        if (p.copyKtoxLib.get()) {
            TranspileCppWorkAction::class.java.classLoader
                .getResourceAsStream("ktox-lib.hpp")
                ?.use { stream -> File(outDir, "ktox-lib.hpp").outputStream().use { stream.copyTo(it) } }
        }

        // Delegate the common pipeline (JAR extraction, @KtoxLibrarySource handling,
        // descriptor generation) to KtoxTranspileRunner.
        KtoxTranspileRunner.run(
            params = KtoxTranspileRunner.Params(
                allSourceFiles = p.allSourceFiles.files,
                changedFiles = p.changedFiles.files,
                removedFiles = p.removedFiles.files,
                incremental = p.incremental.get(),
                classpath = p.classpath.files,
                sourceDirs = sourceDirs,
                outDir = outDir,
                libResDir = p.libraryResourcesDirectory.orNull?.asFile,
                rootNamespace = rootPkg,
                languageId = p.languageId.get(),
                outputFileExtension = p.outputFileExtension.get(),
                temporaryDir = File(p.temporaryDirPath.get()),
            ),
        ) { parsedFiles, filesToProcess, filesToRemove ->
            // Remove stale output files for Kotlin sources that were deleted.
            for (removed in filesToRemove) {
                val relativePath = KtoxTranspileTask.resolveRelativePath(removed, sourceDirs, rootPkg)
                val hppFile = File(outDir, relativePath.removeSuffix(".kt") + ".hpp")
                if (hppFile.exists() && !hppFile.delete()) {
                    logger.warn("Failed to delete stale output file: ${hppFile.absolutePath}")
                }
            }

            if (filesToProcess.isEmpty()) return@run

            val allKtFiles = parsedFiles.keys.toList()
            val transpiler = KotlinToCppTranspiler(p.classpath.files)
            transpiler.use {
                // Build the symbol index from ALL source files so that cross-file
                // include paths remain correct even during incremental rebuilds.
                val symbolIndex = transpiler.buildSymbolIndex(allKtFiles, sourceDirs, rootPkg)
                filesToProcess.forEach { ktFile ->
                    try {
                        // Resolve the package: prefer the already-parsed KtFile to
                        // avoid a redundant parse; fall back to the transpiler if
                        // the file was not in the parsed set for any reason.
                        val pkg = parsedFiles[ktFile]?.packageFqName?.asString() ?: transpiler.packageOf(ktFile)
                        // Honour the includePackages filter (empty = no filter).
                        if (packageFilter.isNotEmpty() && packageFilter.none { pkg.startsWith(it) }) return@forEach
                        val relativePath = KtoxTranspileTask.resolveRelativePath(ktFile, sourceDirs, rootPkg)
                        val result = transpiler.transpileWithMapping(ktFile, skipPackages, rootPkg, symbolIndex, allKtFiles)
                        if (result.content.isNotBlank()) {
                            val hppRelative = relativePath.removeSuffix(".kt") + ".hpp"
                            val outFile = File(outDir, hppRelative)
                            outFile.parentFile?.mkdirs()
                            outFile.writeText(result.content)
                        }
                    } catch (e: Exception) {
                        logger.warn("Failed to transpile ${ktFile.absolutePath}: ${e.message}")
                    }
                }
            }
        }
    }
}
