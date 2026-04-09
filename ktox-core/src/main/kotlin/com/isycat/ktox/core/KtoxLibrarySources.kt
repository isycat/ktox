package com.isycat.ktox.core

import java.io.File
import java.net.URI
import java.net.URL
import java.util.jar.JarFile

/**
 * Shared utilities for handling ktox library sources across all language modules.
 *
 * This object provides the single implementation of the three source-resolution
 * strategies ([resolveSourceFile]) and the classpath-JAR scanning mechanism
 * ([copyFromJars]).  Individual language transpile tasks delegate to these
 * helpers instead of each re-implementing the same logic.
 */
object KtoxLibrarySources {
    /**
     * Returns the classpath resource path of the library descriptor for the
     * given [languageType]: `META-INF/ktox-<languageId>-library.properties`.
     */
    fun descriptorResourcePath(languageType: LanguageType): String =
        "META-INF/ktox-${languageType.id}-library.properties"

    /**
     * Scans all [classpath] JARs for the descriptor named
     * [descriptorResourcePath] and copies listed sources to [outputDir],
     * preserving the output-relative paths recorded in the descriptor.
     *
     * Called on every build (including incremental) so that library sources are
     * always present alongside the transpiled project sources.  On incremental
     * builds [overwrite] is `false` so existing files are not touched; only
     * files that are absent (e.g. because they were just added by a newly
     * declared dependency, or because the output was partially cleaned) are
     * extracted.
     *
     * @param overwrite When `true` (full builds), always extract and overwrite.
     *                  When `false` (incremental builds), skip files that
     *                  already exist in [outputDir].
     */
    fun copyFromJars(
        languageType: LanguageType,
        classpath: Iterable<File>,
        outputDir: File,
        overwrite: Boolean = true,
    ) {
        val descriptorPath = descriptorResourcePath(languageType)
        for (jar in classpath.filter { it.isFile && it.extension == "jar" }) {
            try {
                JarFile(jar).use { zipFile ->
                    val descriptorEntry = zipFile.getEntry(descriptorPath) ?: return@use
                    val props = java.util.Properties()
                    zipFile.getInputStream(descriptorEntry).use { props.load(it) }
                    for ((outputPath, resourcePath) in props) {
                        val outFile = File(outputDir, outputPath as String)
                        if (!overwrite && outFile.exists()) continue
                        val entry = zipFile.getEntry(resourcePath as String) ?: continue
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
     *
     * Resolution rules:
     * - `"classpath:<resource>"` — extracts the named resource from any JAR on
     *   [classpath] into [downloadCacheDir].
     * - `"http://…"` / `"https://…"` — downloads the URL to [downloadCacheDir].
     * - Anything else — interpreted as a path relative to [kotlinSourceFile]'s
     *   parent directory.
     *
     * Returns `null` when the source cannot be resolved (resource not found,
     * network failure, file missing, etc.).
     */
    fun resolveSourceFile(
        source: String,
        kotlinSourceFile: File,
        classpath: Iterable<File>,
        downloadCacheDir: File,
    ): File? =
        when {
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
                // Relative path — resolve against the Kotlin source file's parent directory.
                val resolved = File(kotlinSourceFile.parentFile, source)
                if (resolved.exists()) resolved else null
            }
        }
}
