package com.isycat.ktox.js.gradle

import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.KtoxWatchSession
import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.js.JS
import com.isycat.ktox.js.KotlinToJsTranspiler
import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * The JavaScript EMISSION step of a transpile run — the `doTranspile` half of the shared
 * [com.isycat.ktox.core.gradle.KtoxTranspileRunner] pipeline: the cross-file symbol index (project
 * + dependency-jar libraries), the two-phase batch (serial lowering, parallel emission), and the
 * output writes.
 *
 * ONE implementation for the build's [TranspileJsWorkAction] and the `dev` watch session
 * ([com.isycat.ktox.js.KotlinToJsWatchSession]): what a batch emits is decided here and nowhere
 * else, so the two cannot drift.
 */
object JsTranspileStep {
    class Options(
        val sourceDirs: Set<File>,
        val outDir: File,
        val rootNamespace: String,
        val skipImportPackages: Set<String>,
        val classpath: Set<File>,
        /** See [com.isycat.ktox.core.KtoxLibraryOverlay] — their symbol indexes layer over the classpath's. */
        val libraryOverlays: List<com.isycat.ktox.core.KtoxLibraryOverlay> = emptyList(),
    )

    fun run(
        transpiler: KotlinToJsTranspiler,
        parsedFiles: Map<File, KtFile>,
        filesToProcess: Set<File>,
        options: Options,
    ): KtoxWatchSession.StepResult {
        if (filesToProcess.isEmpty()) return KtoxWatchSession.StepResult(emptyList(), emptyList())
        val written = mutableListOf<File>()
        val deleted = mutableListOf<File>()

        val allParsedList = parsedFiles.values.toList()
        // Build the symbol index from ALL source files (the runner's PSI — the File-based
        // overload would re-parse the whole module into THIS parser) so cross-file import
        // paths stay correct even when only a subset of files is being re-transpiled
        // incrementally. Merge the library symbol index so that library imports resolve to
        // the correct path even when the file name differs from the FQN default.
        val projectSymbolIndex =
            transpiler.buildSymbolIndexFromParsed(
                parsedFiles.entries.map { (f, ktf) -> f to ktf },
                options.sourceDirs,
                options.rootNamespace,
            )
        val librarySymbolIndex =
            com.isycat.ktox.core.KtoxLibraryOverlay.symbolIndex(LanguageType.JS, options.classpath, options.libraryOverlays)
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
        // Two-phase batch: serial K1 prime + lowering, PARALLEL emission — see
        // [KotlinToJsTranspiler.transpileBatchWithMapping]. (Failure handling lives in the
        // batch: a failing file fails the build with the file named.)
        val batchInputs =
            filesToProcess.mapNotNull { ktFile ->
                val parsedKtFile = parsedFiles[ktFile] ?: return@mapNotNull null
                parsedKtFile to com.isycat.ktox.core.KtoxOutputPaths.resolveRelativePath(ktFile, options.sourceDirs, options.rootNamespace)
            }
        val results =
            transpiler.transpileBatchWithMapping(
                files = batchInputs,
                skipImportPackages = options.skipImportPackages,
                rootNamespace = options.rootNamespace,
                symbolIndex = symbolIndex,
                allParsedFiles = allParsedList,
            )
        results.forEach { (relativePath, result) ->
            val jsRelative = relativePath.removeSuffix(".kt") + ".js"
            val outFile = File(options.outDir, jsRelative)
            if (result.content.isNotBlank()) {
                outFile.parentFile?.mkdirs()
                outFile.writeText(result.content)
                written += outFile
            } else if (outFile.exists()) {
                // The source now emits nothing - its previous output is stale.
                outFile.delete()
                deleted += outFile
            }
        }
        if (com.isycat.ktox.core.KtoxTiming.enabled) {
            com.isycat.ktox.core.KtoxTiming.dumpCounters("js")
        }
        return KtoxWatchSession.StepResult(written, deleted)
    }
}
