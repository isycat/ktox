package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import com.isycat.ktox.lua.LUA
import com.isycat.ktox.lua.transpiler.LuaVersion
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.workers.WorkQueue
import java.io.File

/**
 * Gradle task that transpiles Kotlin `.kt` source files to Lua `.lua` files.
 *
 * Input source directories are discovered from the `main` source set by
 * [com.isycat.ktox.lua.KotlinToLuaPlugin].  Output files are written under [outputDirectory],
 * mirroring the original package structure so that `foo/Bar.kt` becomes
 * `foo/Bar.lua`.
 *
 * Library-source handling (JAR extraction, explicit-source copying, descriptor
 * generation) is provided by the [KtoxTranspileTask] base class.
 */
// CACHEABLE: emission is deterministic for identical (sources, classpath, params) —
// verified byte-identical across serial/parallel runs — so `clean` builds restore from
// the build cache instead of re-transpiling (the single biggest `clean syncAddon` cost).
@org.gradle.api.tasks.CacheableTask
abstract class TranspileKotlinToLuaTask : KtoxTranspileTask() {
    override val languageType: LanguageType = LanguageType.LUA
    override val outputFileExtension: String = "lua"

    /**
     * Import FQN prefixes that should NOT generate a `require()` call in the
     * transpiled output.  Defaults to [com.isycat.ktox.lua.transpiler.LuaFileTranspiler.Companion.DEFAULT_SKIP_REQUIRE_PACKAGES].
     */
    @get:Input
    abstract val skipRequirePackages: SetProperty<String>

    /**
     * When `true`, a `mappings.yaml` source-map file is written alongside the
     * generated Lua files.  Defaults to `false` — the YAML is off by default
     * because the per-module `ktox_sourcemap_traceback(...)` call already
     * embeds all necessary mapping data at runtime.
     *
     * Enable to produce a human-readable Lua→Kotlin line-mapping file useful
     * for offline debugging tools:
     * ```kotlin
     * kotlinToLua {
     *     writeMappingsYaml.set(true)
     * }
     * ```
     */
    @get:Input
    abstract val writeMappingsYaml: Property<Boolean>

    /**
     * When `true` (the default), LuaLS type annotation comments are emitted in the
     * generated Lua output.  Controlled via the `kotlinToLua { emitLuaLsAnnotations }`
     * Gradle DSL property.
     *
     * The system property `-Dktox.lua.emitLuaLsAnnotations=false` always takes
     * precedence over this value and can be used to disable annotations globally
     * without modifying build scripts (e.g. in CI pipelines).
     */
    @get:Input
    abstract val emitLuaLsAnnotations: Property<Boolean>

    /**
     * SIMPLE names of file-level annotations whose files are excluded from transpilation
     * (build-time data files; see `kotlinToLua { excludeFileAnnotations }`).
     */
    @get:Input
    abstract val excludeFileAnnotations: SetProperty<String>

    /**
     * Target Lua language version, selecting how integer bitwise operators are emitted
     * ([LuaVersion.LUA_5_1] `bit` library form by default, [LuaVersion.LUA_5_3] native operators).
     */
    @get:Input
    abstract val luaVersion: Property<LuaVersion>

    override fun submitWork(
        workQueue: WorkQueue,
        allSourceFiles: Set<File>,
        changedFiles: Set<File>,
        removedFiles: Set<File>,
        incremental: Boolean,
    ) {
        workQueue.submit(TranspileLuaWorkAction::class.java) { p ->
            p.workerClasspath.from(workerClasspath)
            p.allSourceFiles.from(allSourceFiles)
            p.changedFiles.from(changedFiles)
            p.removedFiles.from(removedFiles)
            p.incremental.set(incremental)
            p.sourceDirectories.from(sourceDirectories)
            p.resolutionSources.from(resolutionSources)
            p.classpath.from(classpath)
            p.outputDirectory.set(outputDirectory)
            p.libraryResourcesDirectory.set(libraryResourcesDirectory)
            p.rootNamespace.set(rootNamespace)
            p.includePackages.set(includePackages)
            p.copyKtoxLib.set(copyKtoxLib)
            p.treatAllAsLibrarySource.set(treatAllAsLibrarySource)
            p.failOnUnsupported.set(failOnUnsupported)
            p.languageId.set(LanguageType.LUA.id)
            p.outputFileExtension.set("lua")
            p.temporaryDirPath.set(temporaryDir.absolutePath)
            p.incrementalStateDirectory.set(incrementalStateDirectory)
            p.skipRequirePackages.set(skipRequirePackages)
            p.writeMappingsYaml.set(writeMappingsYaml)
            p.emitLuaLsAnnotations.set(emitLuaLsAnnotations)
            p.excludeFileAnnotations.set(excludeFileAnnotations)
            p.preserveOutputs.set(preserveOutputs)
            p.luaVersion.set(luaVersion.map { it.name })
        }
    }

    companion object {
        /** See [com.isycat.ktox.lua.LuaSourceMaps.writeMappingsYaml]. */
        internal fun writeMappingsYaml(
            dest: File,
            mappings: Map<String, Pair<String, List<Pair<Int, Int>>>>,
        ) = com.isycat.ktox.lua.LuaSourceMaps.writeMappingsYaml(dest, mappings)

        // ── Test helpers (package-internal) ─────────────────────────────────

        /** @see KtoxLibrarySources.descriptorResourcePath */
        internal val LUA_LIBRARY_DESCRIPTOR: String
            get() = KtoxLibrarySources.descriptorResourcePath(LanguageType.LUA)
    }
}
