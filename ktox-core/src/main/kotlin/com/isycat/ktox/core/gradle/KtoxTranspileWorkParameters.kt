package com.isycat.ktox.core.gradle

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.workers.WorkParameters

/**
 * Base [WorkParameters] for all ktox transpile tasks.
 *
 * Contains the common inputs shared by every language-specific transpile worker.
 * Language-specific sub-interfaces extend this to add extra parameters.
 */
interface KtoxTranspileWorkParameters : WorkParameters {
    /** All Kotlin source files in the source directories. */
    val allSourceFiles: ConfigurableFileCollection

    /** Files that changed in an incremental run (empty for full rebuilds). */
    val changedFiles: ConfigurableFileCollection

    /** Files that were removed in an incremental run (empty for full rebuilds). */
    val removedFiles: ConfigurableFileCollection

    /** `true` when Gradle is performing an incremental build. */
    val isIncremental: Property<Boolean>

    /** Project compile classpath (used for symbol resolution inside the worker). */
    val classpath: ConfigurableFileCollection

    /** Source root directories (needed for computing relative output paths). */
    val sourceDirectories: ConfigurableFileCollection

    /** Directory where transpiled output files are written. */
    val outputDirectory: DirectoryProperty

    /**
     * Directory where the auto-generated library descriptor and bundled
     * target-language sources are written.
     */
    val libraryResourcesDirectory: DirectoryProperty

    /** Root Kotlin namespace to strip when computing output paths. */
    val rootNamespace: Property<String>

    /** Language identifier string (e.g. "lua", "js", "cpp"). */
    val languageId: Property<String>

    /** Output file extension (e.g. "lua", "js", "hpp"). */
    val outputFileExtension: Property<String>

    /** Absolute path of the task's temporary directory (for library source downloads). */
    val temporaryDirPath: Property<String>
}
