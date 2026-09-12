package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.KtoxWatchSession
import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.lua.KotlinToLuaTranspiler
import com.isycat.ktox.lua.LUA
import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * The Lua EMISSION step of a transpile run — the `doTranspile` half of the shared
 * [com.isycat.ktox.core.gradle.KtoxTranspileRunner] pipeline: the cross-file symbol index (project
 * + dependency-jar libraries), the two-phase batch (serial lowering, parallel emission), the
 * output writes, and the consolidated source map.
 *
 * ONE implementation for the build's [TranspileLuaWorkAction] and the `dev` watch session
 * ([com.isycat.ktox.lua.KotlinToLuaWatchSession]): what a batch emits is decided here and nowhere
 * else, so the two cannot drift.
 */
object LuaTranspileStep {
    class Options(
        val sourceDirs: Set<File>,
        val outDir: File,
        val rootNamespace: String,
        val skipRequirePackages: Set<String>,
        val classpath: Set<File>,
        val emitLuaLsAnnotations: Boolean,
        val writeMappingsYaml: Boolean,
        /** See [com.isycat.ktox.core.KtoxLibraryOverlay] — their symbol indexes layer over the classpath's. */
        val libraryOverlays: List<com.isycat.ktox.core.KtoxLibraryOverlay> = emptyList(),
    )

    /** The effective LuaLS-annotation switch: the system property overrides the configured value. */
    fun effectiveEmitLuaLsAnnotations(configured: Boolean): Boolean =
        // The system property overrides the Gradle config for CI environments where annotations
        // should be disabled globally without editing build scripts.
        System.getProperty("ktox.lua.emitLuaLsAnnotations")?.let { it != "false" } ?: configured

    fun run(
        transpiler: KotlinToLuaTranspiler,
        parsedFiles: Map<File, KtFile>,
        filesToProcess: Set<File>,
        incremental: Boolean,
        options: Options,
    ): KtoxWatchSession.StepResult {
        if (filesToProcess.isEmpty()) return KtoxWatchSession.StepResult(emptyList(), emptyList())

        // luaRelativePath → (kotlinRelativePath, dense line-mapping list)
        val allMappings = mutableMapOf<String, Pair<String, List<Pair<Int, Int>>>>()
        val written = mutableListOf<File>()
        val deleted = mutableListOf<File>()

        val allParsedList = parsedFiles.values.toList()

        // Build the cross-file symbol index from ALL parsed files so that cross-file require()
        // paths remain correct even during incremental runs where only a subset of files is
        // being re-transpiled.
        val projectSymbolIndex =
            transpiler.buildSymbolIndexFromParsed(
                parsedFiles.entries.map { (f, ktf) -> f to ktf },
                options.sourceDirs,
                options.rootNamespace,
            )
        // Merge the library symbol index so that imports of library sources (e.g. a top-level
        // function in OnGameEvent.kt) resolve to the correct require path even when the file
        // name differs from the FQN default.
        val librarySymbolIndex =
            com.isycat.ktox.core.KtoxLibraryOverlay.symbolIndex(LanguageType.LUA, options.classpath, options.libraryOverlays)
        // A module's OWN declarations resolve from its sources. A library module's classpath carries its
        // own classes dir, whose generated resources hold the symbol index of its PREVIOUS build: letting
        // that win routed a moved declaration to its old file — and differently in dev, which reads the
        // index the build just wrote. Resolution sources keep the library's paths (they are not under
        // this module's source dirs, so the project index only knows their file name).
        val ownDeclarations =
            transpiler
                .buildSymbolIndexFromParsed(
                    parsedFiles.entries.filter { (file, _) -> options.sourceDirs.any { file.startsWith(it) } }.map { (file, ktFile) -> file to ktFile },
                    options.sourceDirs,
                    options.rootNamespace,
                ).keys
        val symbolIndex = projectSymbolIndex + librarySymbolIndex.filterKeys { it !in ownDeclarations }

        // filesToProcess is already filtered by includePackages and excludeFileAnnotations (the
        // runner's steps 2.6/2.7). Two-phase batch: serial K1 prime + lowering, PARALLEL emission —
        // see [KotlinToLuaTranspiler.transpileBatchWithMapping].
        val batchInputs =
            filesToProcess.mapNotNull { sourceFile ->
                val ktFile = parsedFiles[sourceFile] ?: return@mapNotNull null
                ktFile to com.isycat.ktox.core.KtoxOutputPaths.resolveRelativePath(sourceFile, options.sourceDirs, options.rootNamespace)
            }
        val results =
            transpiler.transpileBatchWithMapping(
                files = batchInputs,
                skipRequirePackages = options.skipRequirePackages,
                rootNamespace = options.rootNamespace,
                symbolIndex = symbolIndex,
                allParsedFiles = allParsedList,
                emitLuaLsAnnotations = effectiveEmitLuaLsAnnotations(options.emitLuaLsAnnotations),
            )
        results.forEach { (relativePath, result) ->
            val luaRelative = relativePath.removeSuffix(".kt") + ".lua"
            val outFile = File(options.outDir, luaRelative)
            if (result.content.isNotBlank()) {
                outFile.parentFile?.mkdirs()
                outFile.writeText(result.content)
                written += outFile
                allMappings[luaRelative] = relativePath to result.mapping
            } else if (outFile.exists()) {
                // The source now emits nothing - its previous output is stale.
                outFile.delete()
                deleted += outFile
            }
        }
        if (com.isycat.ktox.core.KtoxTiming.enabled) {
            com.isycat.ktox.core.KtoxTiming.dumpCounters("lua")
        }

        // Write the consolidated YAML source map only on full builds (an incremental run would
        // produce a partial map for deleted/renamed files until the next full build, so we leave
        // the existing file untouched).
        if (options.writeMappingsYaml && !incremental) {
            com.isycat.ktox.lua.LuaSourceMaps.writeMappingsYaml(File(options.outDir, "mappings.yaml"), allMappings)
        }
        return KtoxWatchSession.StepResult(written, deleted)
    }
}
