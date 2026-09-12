package com.isycat.ktox.core

import java.io.File

/**
 * A library dependency whose transpiled output is produced LIVE beside the consumer — a `dev`
 * watch session over the dependency's own sources — so its output tree and symbol index stand in
 * for whatever the dependency's classpath artifact carries.
 *
 * The build extracts a library's transpiled files and symbol index from its jar (or its build
 * output directories), rebuilt by the build itself before the consumer transpiles. A watch session
 * never rebuilds that artifact: a consumer that kept reading it would re-extract a file whose
 * source was just deleted, resolve a renamed declaration to its old path, and never see a new one.
 * With an overlay, [classpathEntries] are skipped by extraction and the symbol-index readers, and
 * [outDir] / [symbolIndex] — the session's current state — are used instead.
 */
class KtoxLibraryOverlay(
    /** The dependency's entries on the consumer's classpath (its jar, class and resource dirs). */
    val classpathEntries: Set<File>,
    /** The dependency's current transpiled output tree (its own output-relative layout). */
    val outDir: File,
    /** Declaration FQN → output-relative path without extension, for the dependency's sources. */
    val symbolIndex: Map<String, String>,
) {
    /**
     * Copies every `*.[extension]` of [outDir] into [consumerOutDir] at the same relative path —
     * only when the bytes differ — and returns the relative paths, forward-slashed, for the orphan
     * sweep to keep.
     */
    fun deployInto(
        consumerOutDir: File,
        extension: String,
    ): Set<String> {
        if (!outDir.isDirectory) return emptySet()
        val paths = mutableSetOf<String>()
        outDir
            .walkTopDown()
            .filter { it.isFile && it.extension == extension }
            .forEach { file ->
                val rel = file.relativeTo(outDir).invariantSeparatorsPath
                paths += rel
                val target = File(consumerOutDir, rel)
                if (!(target.isFile && target.length() == file.length() && target.readBytes().contentEquals(file.readBytes()))) {
                    target.parentFile?.mkdirs()
                    file.copyTo(target, overwrite = true)
                }
            }
        return paths
    }

    companion object {
        /** [classpath] without the entries any of [overlays] owns. */
        fun classpathWithout(
            classpath: Iterable<File>,
            overlays: Collection<KtoxLibraryOverlay>,
        ): Set<File> {
            if (overlays.isEmpty()) return classpath.toSet()
            val owned = overlays.flatMapTo(HashSet()) { it.classpathEntries.map { f -> f.absoluteFile } }
            return classpath.filterTo(LinkedHashSet()) { it.absoluteFile !in owned }
        }

        /** The library symbol index of [classpath] with every overlay's index layered on top. */
        fun symbolIndex(
            languageType: LanguageType,
            classpath: Iterable<File>,
            overlays: Collection<KtoxLibraryOverlay>,
        ): Map<String, String> {
            val fromClasspath = KtoxLibrarySources.readLibrarySymbolIndex(languageType, classpathWithout(classpath, overlays))
            if (overlays.isEmpty()) return fromClasspath
            val merged = fromClasspath.toMutableMap()
            for (overlay in overlays) merged += overlay.symbolIndex
            return merged
        }
    }
}
