package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.annotations.LanguageType
import com.isycat.ktox.cpp.CPP
import com.isycat.ktox.cpp.KotlinToCppTranspiler
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.work.DisableCachingByDefault
import org.gradle.work.InputChanges
import java.io.File

@DisableCachingByDefault(because = "Transpilation depends on the Kotlin compiler environment and classpath, not just the declared inputs")
abstract class TranspileKotlinToCppTask : KtoxTranspileTask() {

    override val languageType: LanguageType = LanguageType.CPP
    override val outputFileExtension: String = "hpp"

    @get:Input
    abstract val includePackages: ListProperty<String>

    @get:Input
    abstract val skipIncludePackages: SetProperty<String>

    @get:Input
    abstract val copyKtoxLib: Property<Boolean>

    override fun doTranspile(inputChanges: InputChanges, filesToProcess: Set<File>, filesToRemove: Set<File>) {
        val outDir = outputDirectory.get().asFile
        outDir.mkdirs()

        if (copyKtoxLib.get()) {
            val ktoxLib = javaClass.classLoader.getResourceAsStream("ktox-lib.hpp")
            if (ktoxLib != null) {
                File(outDir, "ktox-lib.hpp").outputStream().use { out -> ktoxLib.copyTo(out) }
            }
        }

        for (removed in filesToRemove) {
            val relativePath = KtoxTranspileTask.resolveRelativePath(removed, sourceDirectories.files, rootNamespace.get())
            val hppFile = File(outDir, relativePath.removeSuffix(".kt") + ".hpp")
            if (hppFile.exists() && !hppFile.delete()) {
                logger.warn("Failed to delete stale output file: ${hppFile.absolutePath}")
            }
        }

        val packageFilter = includePackages.get()
        val skipPackages = skipIncludePackages.get()
        val rootPkg = rootNamespace.get()

        val allKtFiles = sourceDirectories.asFileTree.matching { it.include("**/*.kt") }.files
        if (allKtFiles.isEmpty()) return

        val transpiler = KotlinToCppTranspiler(classpath.files)
        transpiler.use {
            val symbolIndex = transpiler.buildSymbolIndex(allKtFiles, sourceDirectories.files, rootPkg)

            filesToProcess.forEach { ktFile ->
                try {
                    val pkg = transpiler.packageOf(ktFile)
                    if (packageFilter.isNotEmpty() && packageFilter.none { pkg.startsWith(it) }) {
                        return@forEach
                    }
                    val relativePath = KtoxTranspileTask.resolveRelativePath(ktFile, sourceDirectories.files, rootPkg)
                    val result = transpiler.transpileWithMapping(
                        ktFile, skipPackages, rootPkg, symbolIndex, allKtFiles,
                    )
                    if (result.content.isNotBlank()) {
                        val hppRelative = relativePath.removeSuffix(".kt") + ".hpp"
                        val outFile = File(outDir, hppRelative)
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
