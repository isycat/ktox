package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxWarmPool
import com.isycat.ktox.core.KtoxWatchSession
import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.js.gradle.JsTranspileStep
import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * Long-lived watch session for the `dev` live build — JavaScript side.
 *
 * A [KtoxWatchSession]: every batch is the build's own pipeline (the shared runner plus
 * [JsTranspileStep]) over one persistent [KotlinToJsTranspiler], so what a batch emits is what
 * the `transpileKotlinToV8Js` / `transpileKotlinToJs` task would emit for the same sources. See
 * the base class for the parity argument and the initial-build contract.
 *
 * @param useV8 When `true` (the default for inline-script targets) the session uses the V8
 *   file transpiler; when `false` the ESModule one.
 * @param copyKtoxLib When `true`, the runtime and the companion libs the sources need are
 *   deployed into [outDir]. `false` for shared/library modules — the consumer owns the runtime.
 * @param envConfig The environment's print functions and syntax level — the consuming plugin's
 *   values (panorama: `$.Msg`, no optional chaining), exactly as the build task is configured.
 */
class KotlinToJsWatchSession(
    classpath: Iterable<File> = emptyList(),
    sourceDirs: Collection<File>,
    rootNamespace: String,
    private val skipImportPackages: Set<String>,
    outDir: File,
    useV8: Boolean = true,
    copyKtoxLib: Boolean = true,
    /** Extra companion libs to always deploy (same as the task's additionalCompanionLibs). */
    private val additionalCompanionLibs: Set<String> = emptySet(),
    /** Same exclusion the build applies (files carrying these markers are build-time data). */
    excludeFileAnnotations: Set<String> = emptySet(),
    /** Output-relative paths the ORPHAN SWEEP must never delete (other tooling's generated files). */
    preserveOutputs: () -> Set<String> = { emptySet() },
    /** Progress lines (the dev runtime's console). */
    log: (String) -> Unit = {},
    /**
     * Kotlin sources of local project dependencies — RESOLUTION context only, parsed beside the
     * sources and never transpiled. See [com.isycat.ktox.lua.KotlinToLuaWatchSession].
     */
    resolutionSourceDirs: Collection<File> = emptyList(),
    /** The build task's temporary dir. */
    scratchDir: File = File(outDir.parentFile ?: outDir, ".ktox-watch-js"),
    /** The build task's incremental state dir, so the session continues its incremental state. */
    stateDir: File = scratchDir,
    includePackages: List<String> = emptyList(),
    treatAllAsLibrarySource: Boolean = false,
    failOnUnsupported: Boolean = true,
    envConfig: JsEnvConfig = JsEnvConfig(),
    /** Dependencies transpiled live by sibling sessions — see [KtoxWatchSession.Config.libraryOverlays]. */
    libraryOverlays: () -> List<com.isycat.ktox.core.KtoxLibraryOverlay> = { emptyList() },
) : KtoxWatchSession(
        // Stable jar copies: a session pins its classpath for its whole life — over the originals
        // that pins a dependency project's build/libs jar and fails its clean on Windows.
        KotlinToJsTranspiler(
            KtoxWarmPool.stableClasspath(classpath, always = true),
            useV8 = useV8,
            envConfig = envConfig,
            failOnUnsupported = failOnUnsupported,
        ),
        LanguageType.JS,
        "js",
        Config(
            classpath = classpath.toSet(),
            sourceDirs = sourceDirs.toList(),
            resolutionSourceDirs = resolutionSourceDirs.toList(),
            outDir = outDir,
            scratchDir = scratchDir,
            stateDir = stateDir,
            rootNamespace = rootNamespace,
            includePackages = includePackages,
            copyKtoxLib = copyKtoxLib,
            treatAllAsLibrarySource = treatAllAsLibrarySource,
            failOnUnsupported = failOnUnsupported,
            excludeFileAnnotations = excludeFileAnnotations,
            preserveOutputs = preserveOutputs,
            libraryOverlays = libraryOverlays,
            log = log,
        ),
    ) {
    private val transpiler get() = parser as KotlinToJsTranspiler

    private fun stepOptions(overlays: List<com.isycat.ktox.core.KtoxLibraryOverlay>) =
        JsTranspileStep.Options(
            sourceDirs = config.sourceDirs.toSet(),
            outDir = config.outDir,
            rootNamespace = config.rootNamespace,
            skipImportPackages = skipImportPackages,
            classpath = config.classpath,
            libraryOverlays = overlays,
        )

    override fun detectCompanionLibs(parsedFiles: Collection<KtFile>): Set<String> =
        KotlinToJsTranspiler.detectStdlibLibs(parsedFiles) + additionalCompanionLibs

    override fun transpile(
        parsedFiles: Map<File, KtFile>,
        filesToProcess: Set<File>,
        incremental: Boolean,
        libraryOverlays: List<com.isycat.ktox.core.KtoxLibraryOverlay>,
    ): StepResult = JsTranspileStep.run(transpiler, parsedFiles, filesToProcess, stepOptions(libraryOverlays))
}
