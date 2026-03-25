package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import com.isycat.ktox.lua.KotlinToLuaTranspiler
import com.isycat.ktox.lua.LUA
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.work.DisableCachingByDefault
import org.gradle.work.InputChanges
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
@DisableCachingByDefault
abstract class TranspileKotlinToLuaTask : KtoxTranspileTask() {
    override val languageType: LanguageType = LanguageType.LUA
    override val outputFileExtension: String = "lua"

    /**
     * Optional package prefix filter. When non-empty only files whose declared
     * package starts with one of the listed prefixes are transpiled.
     */
    @get:Input
    abstract val includePackages: ListProperty<String>

    /**
     * Import FQN prefixes that should NOT generate a `require()` call in the
     * transpiled output.  Defaults to [com.isycat.ktox.lua.transpiler.LuaFileTranspiler.Companion.DEFAULT_SKIP_REQUIRE_PACKAGES].
     */
    @get:Input
    abstract val skipRequirePackages: SetProperty<String>

    /**
     * When `true` (the default), the `ktox-lib.lua` runtime support file is
     * copied into [outputDirectory].  Set to `false` to skip the copy.
     */
    @get:Input
    abstract val copyKtoxLib: Property<Boolean>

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

    override fun doTranspile(
        inputChanges: InputChanges,
        filesToProcess: Set<File>,
        filesToRemove: Set<File>,
    ) {
        val outDir = outputDirectory.get().asFile
        outDir.mkdirs()

        val rootPkg = rootNamespace.get()
        val skipPackages = skipRequirePackages.get()
        val packageFilter = includePackages.get()

        val allKtFiles = sourceDirectories.asFileTree.matching { it.include("**/*.kt") }.files

        // Delete output files for any removed Kotlin sources.
        for (removed in filesToRemove) {
            val relativePath =
                resolveRelativePath(removed, sourceDirectories.files, rootPkg)
            val luaFile = File(outDir, relativePath.removeSuffix(".kt") + ".lua")
            if (luaFile.exists() && !luaFile.delete()) {
                logger.warn("Failed to delete stale output file: ${luaFile.absolutePath}")
            }
        }

        val transpiler = KotlinToLuaTranspiler(classpath.files)

        // Copy the ktox runtime library.  Always copy on a full rebuild; on incremental
        // runs also copy if the file is absent (e.g. the output directory was cleaned while
        // a previous incremental run left no changed sources to trigger a full rebuild).
        if (copyKtoxLib.get() && (!inputChanges.isIncremental || !File(outDir, "ktox-lib.lua").exists())) {
            val ktoxLib = this::class.java.classLoader.getResourceAsStream("ktox-lib.lua")
            if (ktoxLib != null) {
                File(outDir, "ktox-lib.lua").outputStream().use { out -> ktoxLib.copyTo(out) }
            }
        }

        if (filesToProcess.isEmpty()) {
            transpiler.close()
            return
        }

        // luaRelativePath → (kotlinRelativePath, dense mapping list)
        val allMappings = mutableMapOf<String, Pair<String, List<Pair<Int, Int>>>>()

        transpiler.use {
            // Parse ALL source files once up-front so the same KtFile instances can be
            // reused for every subsequent step (symbol index, stdlib detection, transpilation).
            // Without this cache each step re-reads and re-parses every file from disk,
            // multiplying I/O by the number of steps — the dominant cost on incremental builds.
            val tParse = System.currentTimeMillis()
            val parsedFileCache = allKtFiles.associateWith { transpiler.parseFile(it) }
            val allParsedList = parsedFileCache.values.toList()
            val duration = System.currentTimeMillis() - tParse
            logger.lifecycle("[ktox] Parsed ${parsedFileCache.size} files in ${duration}ms")

            // Detect and copy ktox stdlib companion libs (only on full rebuild to avoid
            // redundant work; newly added imports will be present in the next full build).
            if (copyKtoxLib.get() && !inputChanges.isIncremental) {
                val neededLibs = transpiler.detectStdlibLibs(allParsedList)
                for (lib in neededLibs) {
                    val stream = this::class.java.classLoader.getResourceAsStream("$lib.lua")
                    if (stream != null) {
                        File(outDir, "$lib.lua").outputStream().use { out -> stream.copyTo(out) }
                    }
                }
            }

            // Build the symbol index from the already-parsed KtFile instances — no additional
            // disk I/O.  This must cover ALL source files (not just filesToProcess) so that
            // cross-file require() paths remain correct even during an incremental run.
            val tIndex = System.currentTimeMillis()
            val symbolIndex =
                transpiler.buildSymbolIndexFromParsed(
                    parsedFileCache.entries.map { (f, ktf) -> f to ktf },
                    sourceDirectories.files,
                    rootPkg,
                )
            logger.lifecycle(
                "[ktox] Built symbol index from ${parsedFileCache.size} files in " +
                    "${System.currentTimeMillis() - tIndex}ms  (${symbolIndex.size} symbols)",
            )

            filesToProcess.forEach { sourceFile ->
                try {
                    val ktFile = parsedFileCache[sourceFile]
                    if (ktFile == null) {
                        logger.warn("[ktox] Skipping ${sourceFile.name}: not found in parse cache")
                        return@forEach
                    }
                    val pkg = ktFile.packageFqName.asString()
                    if (packageFilter.isNotEmpty() && packageFilter.none { pkg.startsWith(it) }) {
                        return@forEach
                    }

                    val relativePath =
                        resolveRelativePath(
                            sourceFile,
                            sourceDirectories.files,
                            rootPkg,
                        )
                    val tFile = System.currentTimeMillis()
                    // System property overrides the Gradle config for CI environments.
                    val effectiveEmitAnnotations =
                        System
                            .getProperty("ktox.lua.emitLuaLsAnnotations")
                            ?.let { it != "false" }
                            ?: emitLuaLsAnnotations.get()
                    val result =
                        transpiler.transpileWithMapping(
                            ktFile,
                            skipPackages,
                            rootPkg,
                            symbolIndex,
                            relativePath,
                            allParsedList,
                            effectiveEmitAnnotations,
                        )
                    logger.lifecycle(
                        "[ktox] Transpiled ${sourceFile.name} in ${System.currentTimeMillis() - tFile}ms",
                    )
                    if (result.content.isNotBlank()) {
                        val luaRelative = relativePath.removeSuffix(".kt") + ".lua"
                        val outFile = File(outDir, luaRelative)
                        outFile.parentFile?.mkdirs()
                        outFile.writeText(result.content)
                        allMappings[luaRelative] = relativePath to result.mapping
                        logger.info("Transpiled ${sourceFile.name} -> ${outFile.relativeTo(outDir)}")
                    }
                } catch (e: Exception) {
                    logger.warn("Failed to transpile ${sourceFile.absolutePath}: ${e.message}")
                }
            }
        }

        // Write the consolidated source mapping file only when explicitly enabled
        // and only during a full rebuild (incremental runs leave the existing file
        // untouched — it may be stale for deleted/renamed files until the next full rebuild).
        if (writeMappingsYaml.get() && !inputChanges.isIncremental) {
            writeMappingsYaml(File(outDir, "mappings.yaml"), allMappings)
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
