package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxWarmPool
import com.isycat.ktox.core.KtoxWatchSession
import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.lua.gradle.LuaTranspileStep
import com.isycat.ktox.lua.transpiler.LuaVersion
import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * Long-lived watch session for the `dev` live build — Lua side.
 *
 * A [KtoxWatchSession]: every batch is the build's own pipeline (the shared runner plus
 * [LuaTranspileStep]) over one persistent [KotlinToLuaTranspiler], so what a batch emits is what
 * the `transpileKotlinToLua` task would emit for the same sources. See the base class for the
 * parity argument and the initial-build contract.
 *
 * Create one session per Lua module, call [initialBuild] once, then route file-system batches
 * to [onBatch]. Close it when done to release the PSI environment.
 */
class KotlinToLuaWatchSession(
    classpath: Iterable<File> = emptyList(),
    sourceDirs: Collection<File>,
    rootNamespace: String,
    private val skipRequirePackages: Set<String>,
    outDir: File,
    copyKtoxLib: Boolean = true,
    excludeFileAnnotations: Set<String> = emptySet(),
    /** Output-relative paths the ORPHAN SWEEP must never delete (other tooling's generated files). */
    preserveOutputs: () -> Set<String> = { emptySet() },
    /** Progress lines (the dev runtime's console). */
    log: (String) -> Unit = {},
    /**
     * Kotlin sources of local project dependencies — RESOLUTION context only, parsed beside the
     * sources and never transpiled, exactly the full build's `resolutionSources`.
     */
    resolutionSourceDirs: Collection<File> = emptyList(),
    /** The build task's temporary dir. */
    scratchDir: File = File(outDir.parentFile ?: outDir, ".ktox-watch-lua"),
    /** The build task's incremental state dir, so the session continues its incremental state. */
    stateDir: File = scratchDir,
    includePackages: List<String> = emptyList(),
    treatAllAsLibrarySource: Boolean = false,
    failOnUnsupported: Boolean = true,
    luaVersion: LuaVersion = LuaVersion.LUA_5_1,
    private val emitLuaLsAnnotations: Boolean = true,
    private val writeMappingsYaml: Boolean = false,
    /** Dependencies transpiled live by sibling sessions — see [KtoxWatchSession.Config.libraryOverlays]. */
    libraryOverlays: () -> List<com.isycat.ktox.core.KtoxLibraryOverlay> = { emptyList() },
) : KtoxWatchSession(
        // Stable jar copies: a session pins its classpath for its whole life — over the originals
        // that pins a dependency project's build/libs jar and fails its clean on Windows.
        KotlinToLuaTranspiler(
            KtoxWarmPool.stableClasspath(classpath, always = true),
            failOnUnsupported = failOnUnsupported,
            luaVersion = luaVersion,
        ),
        LanguageType.LUA,
        "lua",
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
    private val transpiler get() = parser as KotlinToLuaTranspiler

    private fun stepOptions(overlays: List<com.isycat.ktox.core.KtoxLibraryOverlay>) =
        LuaTranspileStep.Options(
            sourceDirs = config.sourceDirs.toSet(),
            outDir = config.outDir,
            rootNamespace = config.rootNamespace,
            skipRequirePackages = skipRequirePackages,
            classpath = config.classpath,
            emitLuaLsAnnotations = emitLuaLsAnnotations,
            writeMappingsYaml = writeMappingsYaml,
            libraryOverlays = overlays,
        )

    override fun detectCompanionLibs(parsedFiles: Collection<KtFile>): Set<String> =
        KotlinToLuaTranspiler.detectStdlibLibs(parsedFiles)

    override fun detectDeployedLibs(outDir: File): Set<String> = KotlinToLuaTranspiler.detectDeployedRuntimeLibs(outDir)

    override fun transpile(
        parsedFiles: Map<File, KtFile>,
        filesToProcess: Set<File>,
        incremental: Boolean,
        libraryOverlays: List<com.isycat.ktox.core.KtoxLibraryOverlay>,
    ): StepResult = LuaTranspileStep.run(transpiler, parsedFiles, filesToProcess, incremental, stepOptions(libraryOverlays))
}
