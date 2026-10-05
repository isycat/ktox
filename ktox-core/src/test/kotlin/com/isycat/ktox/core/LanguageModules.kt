package com.isycat.ktox.core

import java.io.File

/**
 * The language modules of this repository, found rather than listed, so that a new language is held to the same
 * architecture ratchets the moment it exists.
 *
 * Shared by the ratchets themselves ([LanguageModulesRenderOnlyTest], [TargetRuntimeGlobalsAreReservedTest]): each
 * asks a different question of the same set, and a set written out twice is a set that drifts.
 */
internal object LanguageModules {
    /**
     * `ktox-*` modules that render nothing: core decides, the annotations are a consumer-facing surface, the
     * conformance corpus is Kotlin every language runs, and the runtime library is Kotlin every language transpiles.
     */
    val NOT_LANGUAGES = setOf("ktox-core", "ktox-annotations", "ktox-conformance", "ktox-runtime")

    val repoRoot: File = File("..").absoluteFile.normalize()

    /** Every language module with Kotlin sources, by name. */
    fun all(): List<File> =
        repoRoot
            .listFiles { f -> f.isDirectory && f.name.startsWith("ktox-") && f.name !in NOT_LANGUAGES }
            .orEmpty()
            .filter { File(it, "src/main/kotlin").isDirectory }
            .sortedBy { it.name }
}
