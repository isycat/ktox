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
     * Returns the classpath resource path of the symbol-index descriptor for the
     * given [languageType]: `META-INF/ktox-<languageId>-symbol-index.properties`.
     *
     * The symbol index maps declaration FQNs to the output-relative file path
     * (without the target-language extension) of the file that contains that
     * declaration.  Consuming projects load this index so that import resolution
     * works correctly for library sources whose Kotlin file name differs from
     * the default FQN-derived path (e.g. a top-level function `onGameEvent`
     * declared in `OnGameEvent.kt`).
     */
    fun symbolIndexResourcePath(languageType: LanguageType): String =
        "META-INF/ktox-${languageType.id}-symbol-index.properties"

    /**
     * Reads the FQN symbol index for [languageType] from all [classpath] entries
     * that contain a `META-INF/ktox-<lang>-symbol-index.properties` descriptor.
     *
     * Handles both JAR files and directories, including the sibling-resources-dir
     * pattern used by Gradle composite builds (see [copyFromJars]).
     *
     * @return a map from declaration FQN to the output-relative path of its
     *   containing file (without the target-language extension), suitable for
     *   merging into the project-level symbol index passed to the transpiler.
     */
    fun readLibrarySymbolIndex(
        languageType: LanguageType,
        classpath: Iterable<File>,
    ): Map<String, String> {
        val indexPath = symbolIndexResourcePath(languageType)
        val result = mutableMapOf<String, String>()
        val visitedDirs = mutableSetOf<File>()
        for (entry in classpath) {
            when {
                entry.isFile && entry.extension == "jar" ->
                    readPropertiesFromJar(entry, indexPath, result)
                entry.isDirectory -> {
                    if (visitedDirs.add(entry)) {
                        readPropertiesFromDirectory(entry, indexPath, result)
                    }
                    val sibling = siblingResourcesDir(entry)
                    if (sibling != null && sibling.isDirectory && visitedDirs.add(sibling)) {
                        readPropertiesFromDirectory(sibling, indexPath, result)
                    }
                    // Also scan the raw transpile output directory (composite build pattern).
                    val generated = siblingGeneratedLibResourcesDir(entry, languageType)
                    if (generated != null && generated.isDirectory && visitedDirs.add(generated)) {
                        readPropertiesFromDirectory(generated, indexPath, result)
                    }
                }
            }
        }
        return result
    }

    /**
     * The resource path of a symbol index for ANY target language — the shape
     * [symbolIndexResourcePath] writes. Used where a listing is free (a classpath DIRECTORY); a
     * jar is asked by name instead, see [RECORDED_LANGUAGE_IDS].
     */
    private val SYMBOL_INDEX_PATH = Regex("""META-INF/ktox-[A-Za-z0-9_]+-symbol-index\.properties""")

    /**
     * Every declaration FQN a ktox LIBRARY on [classpath] emitted, read off the symbol indices its
     * archives carry beside their transpiled output — the record the library plugins write, in
     * every language a library was built for.
     *
     * This is the fact that tells a jar class ktox EMITTED (questkit's `QuestDef`, whose emitted
     * table really does answer `getIsResolved()`) from a jar class that only TYPES a foreign
     * object (the panorama layout DSL's `Panel` over the engine's own panel, a dota extern face).
     * A consumer's frontend cannot tell them apart from descriptors alone — both are compiled
     * Kotlin with getters and supertypes — and reading the second as if ktox had emitted it calls
     * accessors the engine object does not have. A jar with no record contributes nothing here:
     * nothing in it was emitted, so nothing in it is named or shaped by ktox's own rules.
     */
    fun readEmittedDeclarations(classpath: Iterable<File>): Set<String> {
        val fqns = mutableSetOf<String>()
        val visitedDirs = mutableSetOf<File>()
        for (entry in classpath) {
            when {
                entry.isFile && entry.extension == "jar" -> readEmittedFromJar(entry, fqns)
                entry.isDirectory -> {
                    if (visitedDirs.add(entry)) readEmittedFromDirectory(entry, fqns)
                    val sibling = siblingResourcesDir(entry)
                    if (sibling != null && sibling.isDirectory && visitedDirs.add(sibling)) {
                        readEmittedFromDirectory(sibling, fqns)
                    }
                    for (generated in generatedLibResourcesDirs(entry)) {
                        if (visitedDirs.add(generated)) readEmittedFromDirectory(generated, fqns)
                    }
                }
            }
        }
        return fqns
    }

    /**
     * The language ids a JAR's records are looked up under. A jar is asked for each by name rather
     * than walked entry by entry: every classpath jar would otherwise be enumerated in full, and
     * almost none of them carry a record at all. A new target language adds its id here; a
     * classpath directory needs no list, its META-INF is listed against [SYMBOL_INDEX_PATH].
     */
    private val RECORDED_LANGUAGE_IDS = listOf("lua", "js", "cpp")

    private fun readEmittedFromJar(
        jar: File,
        into: MutableSet<String>,
    ) {
        try {
            JarFile(jar).use { zipFile ->
                for (id in RECORDED_LANGUAGE_IDS) {
                    val entry = zipFile.getEntry(symbolIndexResourcePath(LanguageType(id))) ?: continue
                    val props = java.util.Properties()
                    zipFile.getInputStream(entry).use { props.load(it) }
                    for (key in props.stringPropertyNames()) into.add(key)
                }
            }
        } catch (_: java.util.zip.ZipException) {
        } catch (_: java.io.IOException) {
        }
    }

    private fun readEmittedFromDirectory(
        dir: File,
        into: MutableSet<String>,
    ) {
        val metaInf = File(dir, "META-INF")
        if (!metaInf.isDirectory) return
        val files = metaInf.listFiles() ?: return
        for (file in files) {
            if (!SYMBOL_INDEX_PATH.matches("META-INF/" + file.name)) continue
            try {
                val props = java.util.Properties()
                file.inputStream().use { props.load(it) }
                for (key in props.stringPropertyNames()) into.add(key)
            } catch (_: java.io.IOException) {
            }
        }
    }

    /**
     * Every `<build>/generated/<language>-library-resources` beside a Gradle classes output
     * directory — the raw transpile output of a composite-build dependency, whose language is not
     * known here (see [siblingGeneratedLibResourcesDir], which asks for one).
     */
    private fun generatedLibResourcesDirs(dir: File): List<File> {
        val langDir = dir.parentFile ?: return emptyList()
        val classesDir = langDir.parentFile ?: return emptyList()
        if (classesDir.name != "classes") return emptyList()
        val buildDir = classesDir.parentFile ?: return emptyList()
        val generated = File(buildDir, "generated")
        val children = generated.listFiles() ?: return emptyList()
        return children.filter { it.isDirectory && it.name.endsWith("-library-resources") }
    }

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
    ): Set<String> {
        // Every output-relative path LISTED by a descriptor (copied this run or already
        // present) — callers use this to account for library files during orphan sweeps.
        val listedPaths = mutableSetOf<String>()
        val descriptorPath = descriptorResourcePath(languageType)
        // Track visited directories to avoid double-scanning when both a classes dir and
        // its sibling resources dir happen to be on the classpath.
        val visitedDirs = mutableSetOf<File>()
        for (entry in classpath) {
            when {
                entry.isFile && entry.extension == "jar" ->
                    listedPaths += copyFromJar(entry, descriptorPath, outputDir, overwrite)
                entry.isDirectory -> {
                    if (visitedDirs.add(entry)) {
                        listedPaths += copyFromDirectory(entry, descriptorPath, outputDir, overwrite)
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
                        listedPaths += copyFromDirectory(sibling, descriptorPath, outputDir, overwrite)
                    }
                    // In a composite build the processed resources (build/resources/main)
                    // may not exist because processResources only runs when the JAR is
                    // needed.  The raw transpile output lives in
                    // build/generated/<lang>-library-resources instead — scan that too.
                    val generated = siblingGeneratedLibResourcesDir(entry, languageType)
                    if (generated != null && generated.isDirectory && visitedDirs.add(generated)) {
                        listedPaths += copyFromDirectory(generated, descriptorPath, outputDir, overwrite)
                    }
                }
            }
        }
        return listedPaths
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

    /**
     * Given a Gradle classes output directory (e.g. `build/classes/kotlin/main`),
     * returns the generated library-resources directory for [languageType]
     * (`build/generated/<languageId>-library-resources`), or `null` when [dir]
     * does not match the expected pattern.
     *
     * In a Gradle composite build, `processResources` (which copies files from
     * `build/generated/<lang>-library-resources` to `build/resources/main`) only
     * runs when the JAR is needed.  The raw transpile output lives in
     * `build/generated/<lang>-library-resources` and must be scanned directly.
     *
     * Pattern: `<root>/classes/<language>/<sourceSet>` → `<root>/generated/<languageId>-library-resources`
     */
    private fun siblingGeneratedLibResourcesDir(dir: File, languageType: LanguageType): File? {
        val langDir = dir.parentFile ?: return null
        val classesDir = langDir.parentFile ?: return null
        if (classesDir.name != "classes") return null
        val buildDir = classesDir.parentFile ?: return null
        return File(buildDir, "generated/${languageType.id}-library-resources")
    }

    private fun readPropertiesFromJar(
        jar: File,
        resourcePath: String,
        result: MutableMap<String, String>,
    ) {
        try {
            JarFile(jar).use { zipFile ->
                val entry = zipFile.getEntry(resourcePath) ?: return
                val props = java.util.Properties()
                zipFile.getInputStream(entry).use { props.load(it) }
                for ((k, v) in props) {
                    if (k is String && v is String) result[k] = v
                }
            }
        } catch (_: java.util.zip.ZipException) {
        } catch (_: java.io.IOException) {
        }
    }

    private fun readPropertiesFromDirectory(
        dir: File,
        resourcePath: String,
        result: MutableMap<String, String>,
    ) {
        val propsFile = File(dir, resourcePath)
        if (!propsFile.exists()) return
        try {
            val props = java.util.Properties()
            propsFile.inputStream().use { props.load(it) }
            for ((k, v) in props) {
                if (k is String && v is String) result[k] = v
            }
        } catch (_: java.io.IOException) {
        }
    }

    private fun copyFromJar(
        jar: File,
        descriptorPath: String,
        outputDir: File,
        overwrite: Boolean,
    ): Set<String> {
        val listed = mutableSetOf<String>()
        try {
            JarFile(jar).use { zipFile ->
                val descriptorEntry = zipFile.getEntry(descriptorPath) ?: return emptySet()
                val props = java.util.Properties()
                zipFile.getInputStream(descriptorEntry).use { props.load(it) }
                for ((outputPath, resourcePath) in props) {
                    listed += outputPath as String
                    val outFile = File(outputDir, outputPath)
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
        return listed
    }

    private fun copyFromDirectory(
        dir: File,
        descriptorPath: String,
        outputDir: File,
        overwrite: Boolean,
    ): Set<String> {
        val descriptorFile = File(dir, descriptorPath)
        if (!descriptorFile.exists()) return emptySet()
        val listed = mutableSetOf<String>()
        val props = java.util.Properties()
        try {
            descriptorFile.inputStream().use { props.load(it) }
            for ((outputPath, resourcePath) in props) {
                listed += outputPath as String
                val outFile = File(outputDir, outputPath)
                if (!overwrite && outFile.exists()) continue
                val src = File(dir, resourcePath as String)
                if (!src.exists()) continue
                outFile.parentFile?.mkdirs()
                src.copyTo(outFile, overwrite = true)
            }
        } catch (_: java.io.IOException) {
            // I/O failures reading a classpath directory should not abort the overall build.
        }
        return listed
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
