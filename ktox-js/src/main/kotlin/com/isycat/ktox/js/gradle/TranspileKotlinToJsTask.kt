package com.isycat.ktox.js.gradle

import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.core.ktoxLibrarySources
import com.isycat.ktox.js.JS
import com.isycat.ktox.js.KotlinToJsTranspiler
import com.isycat.ktox.js.transpiler.JsFileTranspiler
import com.isycat.ktox.js.targets.v8.V8JsFileTranspiler
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.ChangeType
import org.gradle.work.DisableCachingByDefault
import org.gradle.work.Incremental
import org.gradle.work.InputChanges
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
abstract class TranspileKotlinToJsTask : DefaultTask() {

    @get:Incremental
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDirectories: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classpath: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Input
    abstract val skipImportPackages: SetProperty<String>

    @get:Input
    abstract val rootNamespace: Property<String>

    /** When `true`, use the V8 target file transpiler (no module imports). Defaults to `false`. */
    @get:Input
    abstract val useV8Target: Property<Boolean>

    @TaskAction
    fun transpile(inputChanges: InputChanges) {
        val outDir = outputDirectory.get().asFile
        outDir.mkdirs()

        val skipPackages = skipImportPackages.get()
        val rootPkg = rootNamespace.get()
        val v8 = useV8Target.orElse(false).get()

        val allKtFiles = sourceDirectories.asFileTree.matching { it.include("**/*.kt") }.files
        if (allKtFiles.isEmpty()) return

        // Determine which files to process and which outputs to delete.
        val filesToProcess: Set<File>
        val filesToRemove: Set<File>
        if (inputChanges.isIncremental) {
            val changes = inputChanges.getFileChanges(sourceDirectories).toList()
            filesToProcess =
                changes
                    .filter { it.changeType != ChangeType.REMOVED && it.file.extension == "kt" }
                    .map { it.file }
                    .toSet()
            filesToRemove =
                changes
                    .filter { it.changeType == ChangeType.REMOVED && it.file.extension == "kt" }
                    .map { it.file }
                    .toSet()
        } else {
            filesToProcess = allKtFiles
            filesToRemove = emptySet()
        }

        // Delete output files for any removed Kotlin sources.
        for (removed in filesToRemove) {
            val relativePath = resolveRelativePath(removed, sourceDirectories.files, rootPkg)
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

            // Scan classpath JARs for ktox JS library sources bundled by library projects.
            // Only on full rebuild to avoid redundant I/O on incremental runs.
            if (!inputChanges.isIncremental) {
                KtoxLibrarySources.copyFromJars(LanguageType.JS, classpath.files, outDir)
            }

            filesToProcess.forEach { ktFile ->
                try {
                    val relativePath = resolveRelativePath(ktFile, sourceDirectories.files, rootPkg)

                    val parsedKtFile = transpiler.parseFile(ktFile)
                    val librarySources = parsedKtFile.ktoxLibrarySources()
                    if (librarySources.isNotEmpty()) {
                        val jsEntry = librarySources.firstOrNull { it.first == LanguageType.JS.id }
                        if (jsEntry == null) {
                            logger.info(
                                "[ktox] Skipping ${ktFile.name}: @KtoxLibrarySource present " +
                                    "but no 'js' target defined.",
                            )
                            return@forEach
                        }

                        val jsRelative = relativePath.removeSuffix(".kt") + ".js"
                        val outFile = File(outDir, jsRelative)

                        if (jsEntry.second.isEmpty()) {
                            // source = "" → transpile this file normally.
                            val result = transpiler.transpileWithMapping(
                                ktFile, skipPackages, rootPkg, symbolIndex, allKtFiles,
                            )
                            if (result.content.isNotBlank()) {
                                outFile.parentFile?.mkdirs()
                                outFile.writeText(result.content)
                                logger.info("[ktox] Transpiled JS library source ${ktFile.name}")
                            }
                        } else {
                            // source provided → resolve and copy the specified source file.
                            val resolved = KtoxLibrarySources.resolveSourceFile(
                                source = jsEntry.second,
                                kotlinSourceFile = ktFile,
                                classpath = classpath.files,
                                downloadCacheDir = temporaryDir,
                            )
                            if (resolved != null) {
                                outFile.parentFile?.mkdirs()
                                resolved.copyTo(outFile, overwrite = true)
                                logger.info(
                                    "[ktox] Copied JS library source ${ktFile.name} " +
                                        "-> ${outFile.relativeTo(outDir)}",
                                )
                            } else {
                                logger.warn(
                                    "[ktox] Could not resolve KtoxLibrarySource '${jsEntry.second}' " +
                                        "for ${ktFile.name}",
                                )
                            }
                        }
                        return@forEach
                    }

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

    companion object {
        /** @see KtoxLibrarySources.descriptorResourcePath */
        internal val JS_LIBRARY_DESCRIPTOR: String
            get() = KtoxLibrarySources.descriptorResourcePath(LanguageType.JS)

        /** @see KtoxLibrarySources.copyFromJars */
        internal fun copyKtoxJsLibrarySources(classpath: Iterable<File>, outputDir: File) =
            KtoxLibrarySources.copyFromJars(LanguageType.JS, classpath, outputDir)

        /** @see KtoxLibrarySources.resolveSourceFile */
        internal fun resolveLibrarySourceFile(
            source: String,
            kotlinSourceFile: File,
            classpath: Iterable<File>,
            downloadCacheDir: File,
        ): File? = KtoxLibrarySources.resolveSourceFile(source, kotlinSourceFile, classpath, downloadCacheDir)
    }
}
