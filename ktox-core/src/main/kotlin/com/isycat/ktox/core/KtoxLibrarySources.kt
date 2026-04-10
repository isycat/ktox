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
     * Scans all [classpath] entries for the descriptor named
     * [descriptorResourcePath] and copies listed sources to [outputDir],
     * preserving the output-relative paths recorded in the descriptor.
     *
     * Handles both JAR files and directories.  Directories appear on the compile
     * classpath when the dependency is resolved from a Gradle composite build (i.e.
     * `includeBuild`) — in that case Gradle provides the output directories directly
     * instead of building a JAR artifact first.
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
        // Track visited directories to avoid double-scanning when both a classes dir and
        // its sibling resources dir happen to be on the classpath.
        val visitedDirs = mutableSetOf<File>()
        for (entry in classpath) {
            when {
                entry.isFile && entry.extension == "jar" -> copyFromJar(entry, descriptorPath, outputDir, overwrite)
                entry.isDirectory -> {
                    if (visitedDirs.add(entry)) {
                        copyFromDirectory(entry, descriptorPath, outputDir, overwrite)
                    }
                    // In a Gradle composite build, compile classpath entries for project
                    // dependencies are classes directories (e.g. build/classes/kotlin/main),
                    // NOT JARs.  The corresponding resources directory
                    // (build/resources/main) is NOT separately listed on the classpath even
                    // though it contains the ktox library descriptor and transpiled sources.
                    // Detect the standard Gradle layout: <build>/classes/<lang>/<sourceSet>
                    // and also scan the sibling <build>/resources/<sourceSet> directory.
                    val sibling = siblingResourcesDir(entry)
                    if (sibling != null && sibling.isDirectory && visitedDirs.add(sibling)) {
                        copyFromDirectory(sibling, descriptorPath, outputDir, overwrite)
                    }
                }
            }
        }
    }

    /**
     * Given a Gradle classes output directory (e.g. `build/classes/kotlin/main`),
     * returns the sibling resources output directory (`build/resources/main`), or
     * `null` when [dir] does not match the expected pattern.
     *
     * Pattern: `<root>/classes/<language>/<sourceSet>` → `<root>/resources/<sourceSet>`
     */
    private fun siblingResourcesDir(dir: File): File? {
        // dir                  = .../build/classes/kotlin/main
        // dir.parentFile       = .../build/classes/kotlin    (language dir)
        // dir.parentFile x2    = .../build/classes           (must be named "classes")
        // dir.parentFile x3    = .../build                   (project build dir)
        val langDir = dir.parentFile ?: return null           // .../build/classes/kotlin
        val classesDir = langDir.parentFile ?: return null    // .../build/classes
        if (classesDir.name != "classes") return null
        val buildDir = classesDir.parentFile ?: return null   // .../build
        return File(buildDir, "resources/${dir.name}")        // .../build/resources/main
    }

    private fun copyFromJar(
        jar: File,
        descriptorPath: String,
        outputDir: File,
        overwrite: Boolean,
    ) {
        try {
            JarFile(jar).use { zipFile ->
                val descriptorEntry = zipFile.getEntry(descriptorPath) ?: return
                val props = java.util.Properties()
                zipFile.getInputStream(descriptorEntry).use { props.load(it) }
                for ((outputPath, resourcePath) in props) {
                    val outFile = File(outputDir, outputPath as String)
                    if (!overwrite && outFile.exists()) continue
                    val resourceEntry = zipFile.getEntry(resourcePath as String) ?: continue
                    outFile.parentFile?.mkdirs()
                    zipFile.getInputStream(resourceEntry).use { input ->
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

    private fun copyFromDirectory(
        dir: File,
        descriptorPath: String,
        outputDir: File,
        overwrite: Boolean,
    ) {
        val descriptorFile = File(dir, descriptorPath)
        if (!descriptorFile.exists()) return
        val props = java.util.Properties()
        try {
            descriptorFile.inputStream().use { props.load(it) }
            for ((outputPath, resourcePath) in props) {
                val outFile = File(outputDir, outputPath as String)
                if (!overwrite && outFile.exists()) continue
                val src = File(dir, resourcePath as String)
                if (!src.exists()) continue
                outFile.parentFile?.mkdirs()
                src.copyTo(outFile, overwrite = true)
            }
        } catch (_: java.io.IOException) {
            // I/O failures reading a classpath directory should not abort the overall build.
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
                for (classpathEntry in classpath) {
                    when {
                        classpathEntry.isFile && classpathEntry.extension == "jar" -> {
                            try {
                                JarFile(classpathEntry).use { zipFile ->
                                    val entry = zipFile.getEntry(resourcePath) ?: return@use
                                    val tmp =
                                        File(downloadCacheDir, "ktox-lib-${resourcePath.replace('/', '_')}")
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
                        classpathEntry.isDirectory -> {
                            val src = File(classpathEntry, resourcePath)
                            if (src.exists()) return src
                            // Also check the sibling resources directory (composite build pattern).
                            val sibling = siblingResourcesDir(classpathEntry)
                            if (sibling != null) {
                                val sibSrc = File(sibling, resourcePath)
                                if (sibSrc.exists()) return sibSrc
                            }
                        }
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
