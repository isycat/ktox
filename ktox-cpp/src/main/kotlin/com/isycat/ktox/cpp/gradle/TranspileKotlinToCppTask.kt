package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.cpp.KotlinToCppTranspiler
import com.isycat.ktox.cpp.transpiler.CppFileTranspiler
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

internal fun resolveRelativePath(
    file: File,
    sourceDirs: Iterable<File>,
    rootNamespace: String = "",
): String {
    for (srcDir in sourceDirs) {
        if (file.startsWith(srcDir)) {
            val relative = file.relativeTo(srcDir).invariantSeparatorsPath
            if (rootNamespace.isNotEmpty()) {
                val prefix = rootNamespace.replace('.', '/') + "/"
                if (relative.startsWith(prefix)) return relative.removePrefix(prefix)
            }
            return relative
        }
    }
    return file.name
}

@DisableCachingByDefault(because = "Transpilation depends on the Kotlin compiler environment and classpath, not just the declared inputs")
abstract class TranspileKotlinToCppTask : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDirectories: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classpath: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Input
    abstract val includePackages: ListProperty<String>

    @get:Input
    abstract val skipIncludePackages: SetProperty<String>

    @get:Input
    abstract val rootNamespace: Property<String>

    @get:Input
    abstract val copyKtoxLib: Property<Boolean>

    @TaskAction
    fun transpile() {
        val outDir = outputDirectory.get().asFile
        outDir.mkdirs()

        if (copyKtoxLib.get()) {
            val ktoxLib = javaClass.classLoader.getResourceAsStream("ktox-lib.hpp")
            if (ktoxLib != null) {
                File(outDir, "ktox-lib.hpp").outputStream().use { out -> ktoxLib.copyTo(out) }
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

            allKtFiles.forEach { ktFile ->
                try {
                    val pkg = transpiler.packageOf(ktFile)
                    if (packageFilter.isNotEmpty() && packageFilter.none { pkg.startsWith(it) }) {
                        return@forEach
                    }
                    val relativePath = resolveRelativePath(ktFile, sourceDirectories.files, rootPkg)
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
