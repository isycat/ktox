package com.isycat.ktox.js.gradle

import com.isycat.ktox.annotations.LanguageType
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import com.isycat.ktox.js.JS
import com.isycat.ktox.js.KotlinToJsTranspiler
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.work.DisableCachingByDefault
import org.gradle.work.InputChanges
import java.io.File

@DisableCachingByDefault(because = "Transpilation depends on the Kotlin compiler environment and classpath, not just the declared inputs")
abstract class TranspileKotlinToJsTask : KtoxTranspileTask() {

    override val languageType: LanguageType = LanguageType.JS
    override val outputFileExtension: String = "js"

    @get:Input
    abstract val skipImportPackages: SetProperty<String>

    /** When `true`, use the V8 target file transpiler (no module imports). Defaults to `false`. */
    @get:Input
    abstract val useV8Target: Property<Boolean>

    override fun doTranspile(inputChanges: InputChanges, filesToProcess: Set<File>, filesToRemove: Set<File>) {
        val outDir = outputDirectory.get().asFile
        outDir.mkdirs()

        val skipPackages = skipImportPackages.get()
        val rootPkg = rootNamespace.get()
        val v8 = useV8Target.orElse(false).get()

        val allKtFiles = sourceDirectories.asFileTree.matching { it.include("**/*.kt") }.files
        if (allKtFiles.isEmpty()) return

        for (removed in filesToRemove) {
            val relativePath = KtoxTranspileTask.resolveRelativePath(removed, sourceDirectories.files, rootPkg)
            val jsFile = File(outDir, relativePath.removeSuffix(".kt") + ".js")
            if (jsFile.exists() && !jsFile.delete()) {
                logger.warn("Failed to delete stale output file: ${jsFile.absolutePath}")
            }
        }

        if (filesToProcess.isEmpty()) return

        val transpiler = KotlinToJsTranspiler(classpath.files, useV8 = v8)
        transpiler.use {
            // Always build the symbol index from ALL source files so that cross-file
            // import paths in the transpiled output remain correct even when only a
            // subset of files is being re-transpiled.
            val symbolIndex = transpiler.buildSymbolIndex(allKtFiles, sourceDirectories.files, rootPkg)

            filesToProcess.forEach { ktFile ->
                try {
                    val relativePath = KtoxTranspileTask.resolveRelativePath(ktFile, sourceDirectories.files, rootPkg)
                    val result = transpiler.transpileWithMapping(
                        ktFile, skipPackages, rootPkg, symbolIndex, allKtFiles,
                    )
                    if (result.content.isNotBlank()) {
                        val jsRelative = relativePath.removeSuffix(".kt") + ".js"
                        val outFile = File(outDir, jsRelative)
                        outFile.parentFile?.mkdirs()
                        outFile.writeText(result.content)
                        logger.info("Transpiled ${ktFile.name} -> ${outFile.relativeTo(outDir)}")
                    }
                } catch (e: Exception) {
                    logger.warn("Failed to transpile ${ktFile.absolutePath}: ${e.message}")
                }
            }
        }
    }
}
