package com.isycat.ktox.js.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import com.isycat.ktox.js.KotlinToJsTranspiler
import org.gradle.api.logging.Logging
import org.gradle.workers.WorkAction
import java.io.File

/**
 * Classloader-isolated worker that performs Kotlin-to-JavaScript transpilation.
 *
 * Runs inside a Gradle classloader-isolated worker whose classpath includes both
 * the ktox plugin JARs and `kotlin-compiler-embeddable`, keeping KCE off the
 * plugin's own build classpath and resolving the KGP duplicate-artifact warning.
 */
abstract class TranspileJsWorkAction : WorkAction<TranspileJsWorkParameters> {
    private val logger = Logging.getLogger(TranspileJsWorkAction::class.java)

    override fun execute() {
        val p = parameters
        val sourceDirs = p.sourceDirectories.files
        val outDir = p.outputDirectory.get().asFile
        val rootPkg = p.rootNamespace.get()
        val skipPackages = p.skipImportPackages.get()
        val v8 = p.useV8Target.get()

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
                val jsFile = File(outDir, relativePath.removeSuffix(".kt") + ".js")
                if (jsFile.exists() && !jsFile.delete()) {
                    logger.warn("Failed to delete stale output file: ${jsFile.absolutePath}")
                }
            }

            if (filesToProcess.isEmpty()) return@run

            val allKtFiles = parsedFiles.keys.toList()
            val transpiler = KotlinToJsTranspiler(p.classpath.files, useV8 = v8)
            transpiler.use {
                val symbolIndex = transpiler.buildSymbolIndex(allKtFiles, sourceDirs, rootPkg)
                filesToProcess.forEach { ktFile ->
                    try {
                        val relativePath = KtoxTranspileTask.resolveRelativePath(ktFile, sourceDirs, rootPkg)
                        val result = transpiler.transpileWithMapping(ktFile, skipPackages, rootPkg, symbolIndex, allKtFiles)
                        if (result.content.isNotBlank()) {
                            val jsRelative = relativePath.removeSuffix(".kt") + ".js"
                            val outFile = File(outDir, jsRelative)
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
