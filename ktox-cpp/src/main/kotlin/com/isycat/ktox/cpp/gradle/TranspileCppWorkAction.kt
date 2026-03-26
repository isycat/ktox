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
 * Runs inside a Gradle classloader-isolated worker whose classpath includes both
 * the ktox plugin JARs and `kotlin-compiler-embeddable`, keeping KCE off the
 * plugin's own build classpath and resolving the KGP duplicate-artifact warning.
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

        if (p.copyKtoxLib.get()) {
            TranspileCppWorkAction::class.java.classLoader
                .getResourceAsStream("ktox-lib.hpp")
                ?.use { stream -> File(outDir, "ktox-lib.hpp").outputStream().use { stream.copyTo(it) } }
        }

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
                val symbolIndex = transpiler.buildSymbolIndex(allKtFiles, sourceDirs, rootPkg)
                filesToProcess.forEach { ktFile ->
                    try {
                        val pkg = parsedFiles[ktFile]?.packageFqName?.asString() ?: transpiler.packageOf(ktFile)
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
