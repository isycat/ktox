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
            p.skipRequirePackages.set(skipRequirePackages)
            p.writeMappingsYaml.set(writeMappingsYaml)
            p.emitLuaLsAnnotations.set(emitLuaLsAnnotations)
            p.excludeFileAnnotations.set(excludeFileAnnotations)
            p.preserveOutputs.set(preserveOutputs)
            p.luaVersion.set(luaVersion)
        }
    }

    companion object {
        /**
         * Serialise [mappings] to a hand-written YAML file at [dest].
         *
         * Each Lua file section opens with a `source:` key naming the Kotlin
         * source file, followed by range-collapsed line mappings:
         *
         * ```yaml
         * # ktox-lua source mapping
         * features/ControlFlowDemo.lua:
         *   source: features/ControlFlowDemo.kt
         *   1-9: 1
         *   10: 13
         *   11-14: 14
         *   ...
         * ```
         *
         * A single Lua line is emitted as `N: K`; a run of two or more
         * consecutive Lua lines mapping to the same Kotlin line is emitted as
         * `N-M: K`.
         */
        internal fun writeMappingsYaml(
            dest: File,
            mappings: Map<String, Pair<String, List<Pair<Int, Int>>>>,
        ) {
            val sb = StringBuilder()
            sb.appendLine("# ktox-lua source mapping")
            sb.appendLine("# Maps every generated Lua line to the originating Kotlin source file and line.")
            sb.appendLine("# Format:  <lua_file>:  source: <kotlin_file>  <lua_line_or_range>: <kotlin_line>")
            sb.appendLine()
            for ((luaFile, entry) in mappings.entries.sortedBy { it.key }) {
                val (kotlinFile, lines) = entry
                sb.appendLine("${luaFile.replace('\\', '/')}:")
                sb.appendLine("  source: ${kotlinFile.replace('\\', '/')}")
                var i = 0
                while (i < lines.size) {
                    val (startLua, kotlinLine) = lines[i]
                    var endLua = startLua
                    // Extend the run while the Kotlin line is the same and Lua
                    // lines remain consecutive (dense forward-fill guarantees this).
                    while (i + 1 < lines.size &&
                        lines[i + 1].second == kotlinLine &&
                        lines[i + 1].first == endLua + 1
                    ) {
                        i++
                        endLua = lines[i].first
                    }
                    if (startLua == endLua) {
                        sb.appendLine("  $startLua: $kotlinLine")
                    } else {
                        sb.appendLine("  $startLua-$endLua: $kotlinLine")
                    }
                    i++
                }
            }
            dest.writeText(sb.toString())
        }

        // ── Test helpers (package-internal) ─────────────────────────────────

        /** @see KtoxLibrarySources.descriptorResourcePath */
        internal val LUA_LIBRARY_DESCRIPTOR: String
            get() = KtoxLibrarySources.descriptorResourcePath(LanguageType.LUA)
    }
}
