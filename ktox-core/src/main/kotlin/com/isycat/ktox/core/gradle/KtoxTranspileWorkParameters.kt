package com.isycat.ktox.core.gradle

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.provider.Property
import org.gradle.workers.WorkParameters
import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * Base [WorkParameters] for all ktox transpile tasks.
 *
 * Contains the common inputs shared by every language-specific transpile worker.
 * Language-specific sub-interfaces extend this to add extra parameters, each of a type Gradle or the JDK declares:
 * they are set in the plugin's class loader and read in another ([KtoxResidentWorkers]).
 *
 * To convert to a [KtoxTranspileRunner.Params] inside a [KtoxTranspileWork], call [toRunnerParams]:
 * ```kotlin
 * KtoxTranspileRunner.run(parameters.toRunnerParams()) { parsedFiles, filesToProcess -> ... }
 * ```
 */
interface KtoxTranspileWorkParameters : WorkParameters {
    /** The classpath of the loader the work runs in: [KtoxTranspileTask.workerClasspath]. */
    val workerClasspath: ConfigurableFileCollection

    /** All Kotlin source files in the source directories. */
    val allSourceFiles: ConfigurableFileCollection

    /** Files that changed in an incremental run (empty for full rebuilds). */
    val changedFiles: ConfigurableFileCollection

    /** Files that were removed in an incremental run (empty for full rebuilds). */
    val removedFiles: ConfigurableFileCollection

    /** `true` when Gradle is performing an incremental build. */
    val incremental: Property<Boolean>

    /** Project compile classpath (used for symbol resolution inside the worker). */
    val classpath: ConfigurableFileCollection

    /** Source root directories (needed for computing relative output paths). */
    val sourceDirectories: ConfigurableFileCollection

    /** Kotlin sources of local project dependencies — RESOLUTION context only, never transpiled. */
    val resolutionSources: ConfigurableFileCollection

    /** Directory where transpiled output files are written. */
    val outputDirectory: DirectoryProperty

    /**
     * Directory where the auto-generated library descriptor and bundled
     * target-language sources are written.
     */
    val libraryResourcesDirectory: DirectoryProperty

    /** Root Kotlin namespace to strip when computing output paths. */
    val rootNamespace: Property<String>

    /**
     * Package prefix filter.  When non-empty, only files whose declared package
     * starts with one of these prefixes are transpiled.  Empty = no filter.
     */
    val includePackages: ListProperty<String>

    /**
     * When `true`, the language runtime file (`ktox-lib.<outputFileExtension>`)
     * is copied into the output directory.  `false` for languages that ship no
     * runtime file.
     */
    val copyKtoxLib: Property<Boolean>

    /** Language identifier string (e.g. "lua", "js", "cpp"). */
    val languageId: Property<String>

    /** Output file extension (e.g. "lua", "js", "hpp"). */
    val outputFileExtension: Property<String>

    /** Absolute path of the task's temporary directory (for library source downloads). */
    val temporaryDirPath: Property<String>

    /**
     * The task's [KtoxTranspileTask.incrementalStateDirectory]. Unset, the state lives in the temporary
     * directory, which a build-cache restore never brings back.
     */
    val incrementalStateDirectory: DirectoryProperty

    /**
     * When `true`, every transpiled file is automatically registered as a library
     * source and bundled in the output JAR's descriptor — as if every file had
     * `@KtoxLibrarySource` in auto-transpile mode.  Any existing
     * `@KtoxLibrarySource` annotations on individual files are ignored.
     *
     * Set by [com.isycat.ktox.shared.KtoxSharedPlugin] so that shared modules
     * do not require per-file `@KtoxLibrarySource` annotations.
     * Defaults to `false`.
     */
    val treatAllAsLibrarySource: Property<Boolean>

    /**
     * File-level marker annotations that EXCLUDE a file from transpilation (e.g. a file
     * carrying `@file:KvSource` is build-time DATA consumed by other tooling, not runtime
     * code). Language-agnostic: enforced by the shared runner for every target.
     */
    val excludeFileAnnotations: SetProperty<String>

    /**
     * Output-relative paths (forward slashes) the ORPHAN SWEEP must never delete — files
     * other tooling legitimately generates into the output directory (e.g. a plugin's
     * generated entry-point script). Everything else with the output extension that no
     * current source, library, or runtime lib accounts for is pruned after every run.
     */
    val preserveOutputs: SetProperty<String>

    /**
     * When `true` (the default), any unsupported Kotlin construct encountered during
     * transpilation throws a [com.isycat.ktox.core.KtoxUnsupportedException] with a clear
     * error message, failing the build immediately.
     *
     * Set to `false` to restore the legacy behaviour where unsupported constructs produce
     * comment placeholders (C++/JS: `/* unsupported: … */`) or runtime-error calls
     * (Lua: `error("ktox: unsupported …")`) in the generated output instead of aborting.
     *
     * Controlled via the Gradle DSL:
     * ```kotlin
     * kotlinToLua {         // or kotlinToJs / kotlinToCpp
     *     failOnUnsupported.set(false)
     * }
     * ```
     */
    val failOnUnsupported: Property<Boolean>
}

/**
 * Converts this [KtoxTranspileWorkParameters] to the plain [KtoxTranspileRunner.Params]
 * struct expected by [KtoxTranspileRunner.run].
 *
 * Language-specific [KtoxTranspileWork] implementations
 * should call this at the start of their `execute()` method rather than
 * manually constructing [KtoxTranspileRunner.Params] field-by-field:
 * ```kotlin
 * override fun execute(parameters: P) {
 *     KtoxTranspileRunner.run(parameters.toRunnerParams()) { parsedFiles, filesToProcess ->
 *         // language-specific logic only
 *     }
 * }
 * ```
 *
 * @param detectCompanionLibs Optional language-specific companion-library detector.
 *   Passed through to [KtoxTranspileRunner.Params.detectCompanionLibs].  The runner
 *   calls this when [KtoxTranspileWorkParameters.copyKtoxLib] is `true` and copies
 *   the returned lib files into the output directory.  Defaults to no companion libs.
 * @param detectDeployedLibs Optional language-specific detector for runtime libs
 *   referenced by the deployed output (transpiled files plus library sources extracted
 *   from dependency JARs).  Passed through to [KtoxTranspileRunner.Params.detectDeployedLibs].
 *   Defaults to no deployed libs.
 */
fun KtoxTranspileWorkParameters.toRunnerParams(
    detectCompanionLibs: (Collection<KtFile>) -> Set<String> = { emptySet() },
    detectDeployedLibs: (File) -> Set<String> = { emptySet() },
    kotlinRuntime: com.isycat.ktox.core.KtoxKotlinRuntime = com.isycat.ktox.core.KtoxKotlinRuntime.NONE,
): KtoxTranspileRunner.Params =
    KtoxTranspileRunner.Params(
        allSourceFiles = allSourceFiles.files,
        changedFiles = changedFiles.files,
        removedFiles = removedFiles.files,
        incremental = incremental.get(),
        classpath = classpath.files,
        sourceDirs = sourceDirectories.files,
        resolutionOnlySources = resolutionSources.files,
        outDir = outputDirectory.get().asFile,
        libResDir = libraryResourcesDirectory.orNull?.asFile,
        rootNamespace = rootNamespace.get(),
        includePackages = includePackages.get(),
        copyKtoxLib = copyKtoxLib.get(),
        languageId = languageId.get(),
        outputFileExtension = outputFileExtension.get(),
        temporaryDir = File(temporaryDirPath.get()),
        stateDir = incrementalStateDirectory.orNull?.asFile ?: File(temporaryDirPath.get()),
        treatAllAsLibrarySource = treatAllAsLibrarySource.get(),
        failOnUnsupported = failOnUnsupported.get(),
        excludeFileAnnotations = excludeFileAnnotations.getOrElse(emptySet()),
        preserveOutputs = preserveOutputs.getOrElse(emptySet()),
        detectCompanionLibs = detectCompanionLibs,
        // (This was silently DROPPED before - the deployed-runtime-libs gap-fill never ran
        // in the task path, only in dev watch. Passing it through fixes the parity hole.)
        detectDeployedLibs = detectDeployedLibs,
        kotlinRuntime = kotlinRuntime,
    )
