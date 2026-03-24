package com.isycat.ktox.js.gradle

import com.isycat.ktox.core.ktoxLibrarySources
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
import java.net.URI
import java.net.URL
import java.util.jar.JarFile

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
                copyKtoxJsLibrarySources(classpath.files, outDir)
            }

            filesToProcess.forEach { ktFile ->
                try {
                    val relativePath = resolveRelativePath(ktFile, sourceDirectories.files, rootPkg)

                    // Check for @KtoxLibrarySource file annotations.
                    val parsedKtFile = transpiler.parseFile(ktFile)
                    val librarySources = parsedKtFile.ktoxLibrarySources()
                    if (librarySources.isNotEmpty()) {
                        val jsSource = librarySources.firstOrNull { it.first == "js" }
                        if (jsSource != null) {
                            val outRelative = relativePath.removeSuffix(".kt") + ".js"
                            val outFile = File(outDir, outRelative)
                            val resolved = resolveLibrarySourceFile(
                                source = jsSource.second,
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
                                    "[ktox] Could not resolve KtoxLibrarySource '${jsSource.second}' " +
                                        "for ${ktFile.name}",
                                )
                            }
                        } else {
                            logger.info(
                                "[ktox] Skipping ${ktFile.name}: @KtoxLibrarySource present " +
                                    "but no 'js' target defined.",
                            )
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
        /** Descriptor file name inside JARs published by ktox JS library projects. */
        internal const val JS_LIBRARY_DESCRIPTOR = "META-INF/ktox-js-library.properties"

        /**
         * Scans all [classpath] JARs for the [JS_LIBRARY_DESCRIPTOR] and copies
         * listed JS sources to [outputDir].
         */
        internal fun copyKtoxJsLibrarySources(
            classpath: Iterable<File>,
            outputDir: File,
        ) {
            for (jar in classpath.filter { it.isFile && it.extension == "jar" }) {
                try {
                    JarFile(jar).use { zipFile ->
                        val descriptorEntry = zipFile.getEntry(JS_LIBRARY_DESCRIPTOR) ?: return@use
                        val props = java.util.Properties()
                        zipFile.getInputStream(descriptorEntry).use { props.load(it) }
                        for ((outputPath, resourcePath) in props) {
                            val entry = zipFile.getEntry(resourcePath as String) ?: continue
                            val outFile = File(outputDir, outputPath as String)
                            outFile.parentFile?.mkdirs()
                            zipFile.getInputStream(entry).use { input ->
                                outFile.outputStream().use { out -> input.copyTo(out) }
                            }
                        }
                    }
                } catch (_: java.util.zip.ZipException) {
                    // Malformed JARs should not break the build — skip them silently.
                } catch (_: java.io.IOException) {
                    // I/O failures reading a single JAR should not abort the overall build.
                }
            }
        }

        /**
         * Resolves a `@KtoxLibrarySource` [source] specifier to a concrete [File].
         * Supports `"classpath:<resource>"`, HTTP/HTTPS URLs, and relative paths.
         * Returns `null` when the source cannot be resolved.
         */
        internal fun resolveLibrarySourceFile(
            source: String,
            kotlinSourceFile: File,
            classpath: Iterable<File>,
            downloadCacheDir: File,
        ): File? {
            return when {
                source.startsWith("classpath:") -> {
                    val resourcePath = source.removePrefix("classpath:")
                    for (jar in classpath.filter { it.isFile && it.extension == "jar" }) {
                        try {
                            JarFile(jar).use { zipFile ->
                                val entry = zipFile.getEntry(resourcePath) ?: return@use
                                val tmp = File(downloadCacheDir, "ktox-lib-${resourcePath.replace('/', '_')}")
                                tmp.parentFile?.mkdirs()
                                zipFile.getInputStream(entry).use { input ->
                                    tmp.outputStream().use { out -> input.copyTo(out) }
                                }
                                return tmp
                            }
                        } catch (_: java.util.zip.ZipException) {
                            // Malformed JAR — try the next one.
                        } catch (_: java.io.IOException) {
                            // I/O failure reading this JAR — try the next one.
                        }
                    }
                    null
                }
                source.startsWith("http://") || source.startsWith("https://") -> {
                    val fileName = source.substringAfterLast('/')
                    val cacheFile = File(downloadCacheDir, "ktox-lib-download-$fileName")
                    cacheFile.parentFile?.mkdirs()
                    try {
                        URI(source).toURL().openStream().use { input ->
                            cacheFile.outputStream().use { out -> input.copyTo(out) }
                        }
                        cacheFile
                    } catch (_: java.net.MalformedURLException) {
                        null
                    } catch (_: java.io.IOException) {
                        null
                    }
                }
                else -> {
                    val resolved = File(kotlinSourceFile.parentFile, source)
                    if (resolved.exists()) resolved else null
                }
            }
        }
    }
}
