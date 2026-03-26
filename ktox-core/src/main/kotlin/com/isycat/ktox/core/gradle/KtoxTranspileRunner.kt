package com.isycat.ktox.core.gradle

import com.isycat.ktox.annotations.LanguageType
import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.ktoxLibrarySources
import org.gradle.api.logging.Logging
import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * Shared transpilation pipeline used by all ktox language work actions.
 *
 * This object is intentionally NOT a Gradle task or work action — it is a plain
 * utility that contains the common pipeline logic (library-source handling,
 * annotation scanning, descriptor generation) that every language transpiler
 * shares.  Each language's [WorkAction][org.gradle.workers.WorkAction] calls
 * [run] with a language-specific [doTranspile] callback.
 *
 * **Why a separate object?**  With `compileOnly` scoping for
 * `kotlin-compiler-embeddable`, this code must run inside a Gradle worker that
 * has KCE on its isolated classpath — it cannot run directly in the plugin's
 * classloader.  Placing the shared logic here (in `ktox-core.jar`) means it is
 * automatically available to every language's worker classloader via the
 * transitive resolution of the worker classpath.
 */
object KtoxTranspileRunner {
    private val logger = Logging.getLogger(KtoxTranspileRunner::class.java)

    /**
     * Parameters struct that mirrors [KtoxTranspileWorkParameters] using plain
     * Java types so that this class has no hard Gradle API dependency at call sites.
     */
    data class Params(
        val allSourceFiles: Set<File>,
        val changedFiles: Set<File>,
        val removedFiles: Set<File>,
        val isIncremental: Boolean,
        val classpath: Set<File>,
        val sourceDirs: Set<File>,
        val outDir: File,
        val libResDir: File?,
        val rootNamespace: String,
        val languageId: String,
        val outputFileExtension: String,
        val temporaryDir: File,
    )

    /**
     * Executes the full ktox transpilation pipeline.
     *
     * @param params       Common inputs collected from the Gradle work parameters.
     * @param doTranspile  Language-specific transpilation callback.  Receives the
     *   full set of parsed [KtFile] instances, the files to transpile, and the
     *   files to delete.
     */
    fun run(
        params: Params,
        doTranspile: (parsedFiles: Map<File, KtFile>, filesToProcess: Set<File>, filesToRemove: Set<File>) -> Unit,
    ) {
        val outDir = params.outDir
        outDir.mkdirs()

        val languageType = LanguageType(params.languageId)
        val allKtFiles = params.allSourceFiles.filter { it.isFile && it.extension == "kt" }.toSet()

        KotlinParser(params.classpath).use { parser ->
            val parsedFiles = allKtFiles.associateWith { parser.parseFile(it) }

            // Step 1: Copy library sources from dependency JARs (full rebuild only).
            if (!params.isIncremental) {
                KtoxLibrarySources.copyFromJars(languageType, params.classpath, outDir)
            }

            // Step 2: Scan @KtoxLibrarySource annotations; resolve explicit sources.
            val (filesToProcess, filesToRemove, explicitLibraryPaths) =
                prepareFileSets(params, parsedFiles, outDir, languageType)

            // Step 3: Language-specific transpilation.
            doTranspile(parsedFiles, filesToProcess, filesToRemove)

            // Step 4: Auto-transpile paths (source="" on @KtoxLibrarySource).
            val autoTranspilePaths = parsedFiles
                .filterValues { ktFile ->
                    ktFile.ktoxLibrarySources().any { it.first == languageType.id && it.second.isEmpty() }
                }
                .keys
                .map { file -> relativeOutputPath(file, params) }

            val allLibraryPaths = explicitLibraryPaths + autoTranspilePaths
            if (allLibraryPaths.isNotEmpty()) {
                generateLibraryResources(outDir, allLibraryPaths, languageType, params.libResDir)
            }
        }
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private data class FileSets(
        val filesToProcess: Set<File>,
        val filesToRemove: Set<File>,
        val explicitLibraryPaths: List<String>,
    )

    private fun prepareFileSets(
        params: Params,
        parsedFiles: Map<File, KtFile>,
        outDir: File,
        languageType: LanguageType,
    ): FileSets {
        val explicitLibraryPaths = mutableListOf<String>()
        val filesToSkip = mutableSetOf<File>()

        for ((file, ktFile) in parsedFiles) {
            val libSources = ktFile.ktoxLibrarySources()
            if (libSources.isEmpty()) continue

            val entry = libSources.firstOrNull { it.first == languageType.id }
            if (entry == null) {
                // This file has @KtoxLibrarySource but not for our language — skip it entirely.
                filesToSkip.add(file)
                continue
            }

            if (entry.second.isNotEmpty()) {
                // Explicit source mode — resolve the specified file and copy it.
                filesToSkip.add(file)
                val outPath = relativeOutputPath(file, params)
                explicitLibraryPaths.add(outPath)
                val outFile = File(outDir, outPath)
                val shouldCopy = !outFile.exists() || !params.isIncremental || file in params.changedFiles
                if (shouldCopy) {
                    val resolved = KtoxLibrarySources.resolveSourceFile(
                        source = entry.second,
                        kotlinSourceFile = file,
                        classpath = params.classpath,
                        downloadCacheDir = params.temporaryDir,
                    )
                    if (resolved != null) {
                        outFile.parentFile?.mkdirs()
                        resolved.copyTo(outFile, overwrite = true)
                        logger.info("[ktox] Copied library source ${file.name} -> ${outFile.relativeTo(outDir)}")
                    } else {
                        logger.warn("[ktox] Could not resolve KtoxLibrarySource '${entry.second}' for ${file.name}")
                    }
                }
            }
            // source="" → auto-transpile; not in filesToSkip, falls through to doTranspile
        }

        val filesToProcess: Set<File> = if (params.isIncremental) {
            (params.changedFiles - filesToSkip)
        } else {
            (parsedFiles.keys - filesToSkip)
        }

        return FileSets(filesToProcess, params.removedFiles, explicitLibraryPaths)
    }

    private fun generateLibraryResources(
        outDir: File,
        libraryOutputPaths: List<String>,
        languageType: LanguageType,
        libResDir: File?,
    ) {
        if (libResDir == null) return
        libResDir.mkdirs()

        for (outputPath in libraryOutputPaths) {
            val src = File(outDir, outputPath)
            if (!src.exists()) continue
            val dest = File(libResDir, outputPath)
            dest.parentFile?.mkdirs()
            src.copyTo(dest, overwrite = true)
        }

        val descriptorFile = File(libResDir, KtoxLibrarySources.descriptorResourcePath(languageType))
        descriptorFile.parentFile?.mkdirs()
        val sb = StringBuilder()
        sb.appendLine("# ktox ${languageType.id} library sources — auto-generated by transpile${languageType.id.replaceFirstChar { it.uppercaseChar() }}")
        sb.appendLine("# Format: <output-relative-path>=<classpath-resource-path>")
        for (outputPath in libraryOutputPaths.sorted()) {
            val normalised = outputPath.replace('\\', '/')
            sb.appendLine("$normalised=$normalised")
        }
        descriptorFile.writeText(sb.toString())
        logger.lifecycle("[ktox] Generated ${languageType.id} library descriptor with ${libraryOutputPaths.size} source(s)")
    }

    /**
     * Resolves the output file path relative to the output directory for the
     * given [sourceFile], stripping [Params.rootNamespace] and replacing `.kt`.
     */
    fun relativeOutputPath(sourceFile: File, params: Params): String =
        KtoxTranspileTask.resolveRelativePath(sourceFile, params.sourceDirs, params.rootNamespace)
            .removeSuffix(".kt") + ".${params.outputFileExtension}"
}
