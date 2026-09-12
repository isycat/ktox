package com.isycat.ktox.core

import java.io.File

/**
 * Output-path rules shared by every transpile pipeline — the build's work actions and the `dev`
 * watch runtime alike. Plain code on purpose: the watch runtime runs OUTSIDE Gradle, and a helper
 * living on a task class drags the Gradle API into every caller.
 */
object KtoxOutputPaths {
    /**
     * Resolve the path of [file] relative to one of the given [sourceDirs], then strip the
     * [rootNamespace] directory prefix from the front.
     *
     * Uses [File.invariantSeparatorsPath] so the result always uses `/` as the separator
     * regardless of the host OS. Falls back to [File.name] when [file] is not contained in any
     * [sourceDirs].
     */
    fun resolveRelativePath(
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
}
