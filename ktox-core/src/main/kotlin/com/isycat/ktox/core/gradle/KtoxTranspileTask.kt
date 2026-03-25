package com.isycat.ktox.core.gradle

import com.isycat.ktox.annotations.LanguageType
import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.ktoxLibrarySources
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.ChangeType
import org.gradle.work.Incremental
import org.gradle.work.InputChanges
import java.io.File

/**
 * Abstract base class for all ktox transpilation tasks.
 *
 * Provides the complete ktox library-source pipeline:
 * 1. On a full rebuild, copies library sources from dependency JARs to the
 *    output directory ([KtoxLibrarySources.copyFromJars]).
 * 2. Resolves and copies files annotated with `@KtoxLibrarySource(language, source = "…")`
 *    (explicit source mode) before delegation to [doTranspile].
 * 3. Filters out source files whose `@KtoxLibrarySource` annotations target a
 *    different language — those files are silently skipped.
 * 4. Calls the language-specific [doTranspile] with a cleaned-up set of files.
 * 5. After transpilation, generates the `META-INF/ktox-<lang>-library.properties`
 *    descriptor in [libraryResourcesDirectory] for all library sources.
 *
 * **Language tasks only need to implement [doTranspile]** — no library handling
 * required there.  Declaring [languageType] and [outputFileExtension] is the
 * only language-specific configuration needed.
 */
abstract class KtoxTranspileTask : DefaultTask() {

    @get:Incremental
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDirectories: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classpath: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    /**
     * Directory where the auto-generated library descriptor and bundled
     * target-language sources are written.  Wired into the JAR's resource set
     * by [KtoxPluginSupport.wireKtoxLibraryResources].
     *
     * Defaults to `build/generated/<languageId>-library-resources`.
     */
    @get:OutputDirectory
    abstract val libraryResourcesDirectory: DirectoryProperty

    @get:Input
    abstract val rootNamespace: Property<String>

    /** Language type constant for this transpiler, e.g. `LanguageType.LUA`. */
    @get:Internal
    abstract val languageType: LanguageType

    /** File extension produced by this transpiler, e.g. `"lua"`, `"js"`, `"hpp"`. */
    @get:Internal
    abstract val outputFileExtension: String

    // ── Entry point ──────────────────────────────────────────────────────────

    @TaskAction
    fun execute(inputChanges: InputChanges) {
        val outDir = outputDirectory.get().asFile
        outDir.mkdirs()

        val allKtFiles = sourceDirectories.asFileTree.matching { it.include("**/*.kt") }.files

        // Use a single KotlinParser for all pre/post annotation scanning within this task.
        KotlinParser(classpath.files).use { parser ->
            val parsedFiles = allKtFiles.associateWith { parser.parseFile(it) }

            // ── Step 1: Copy library sources from dependency JARs ─────────────────
            if (!inputChanges.isIncremental) {
                KtoxLibrarySources.copyFromJars(languageType, classpath.files, outDir)
            }

            // ── Step 2: Handle explicit library sources and compute file sets ─────
            val (filesToProcess, filesToRemove, explicitLibraryPaths) =
                prepareFileSets(parsedFiles, inputChanges, outDir)

            // ── Step 3: Language-specific transpilation ───────────────────────────
            doTranspile(inputChanges, filesToProcess, filesToRemove)

            // ── Step 4: Generate library descriptor ───────────────────────────────
            // Auto-transpile library sources: annotated with @KtoxLibrarySource(language, source="")
            val autoTranspilePaths = parsedFiles
                .filterValues { ktFile ->
                    ktFile.ktoxLibrarySources().any { it.first == languageType.id && it.second.isEmpty() }
                }
                .keys
                .map { file -> relativeOutputPath(file) }

            val allLibraryPaths = explicitLibraryPaths + autoTranspilePaths
            if (allLibraryPaths.isNotEmpty()) {
                generateLibraryResources(outDir, allLibraryPaths)
            }
        }
    }

    // ── Abstract method for language-specific work ───────────────────────────

    /**
     * Performs language-specific transpilation.
     *
     * [filesToProcess] contains only files that should be compiled: it excludes
     * files with explicit library sources (already handled) and files whose
     * `@KtoxLibrarySource` annotations target a different language.
     *
     * [filesToRemove] lists source files that were deleted; implementations
     * should delete the corresponding output files.
     */
    protected abstract fun doTranspile(
        inputChanges: InputChanges,
        filesToProcess: Set<File>,
        filesToRemove: Set<File>,
    )

    // ── Library source pipeline ───────────────────────────────────────────────

    private data class FileSets(
        val filesToProcess: Set<File>,
        val filesToRemove: Set<File>,
        val explicitLibraryPaths: List<String>,
    )

    private fun prepareFileSets(
        parsedFiles: Map<File, org.jetbrains.kotlin.psi.KtFile>,
        inputChanges: InputChanges,
        outDir: File,
    ): FileSets {
        val explicitLibraryPaths = mutableListOf<String>()
        val filesToSkip = mutableSetOf<File>()

        // Scan ALL source files for library-source annotations.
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
                val outPath = relativeOutputPath(file)
                explicitLibraryPaths.add(outPath)
                val outFile = File(outDir, outPath)
                if (!outFile.exists() || !inputChanges.isIncremental || file in changedFiles(inputChanges)) {
                    val resolved = KtoxLibrarySources.resolveSourceFile(
                        source = entry.second,
                        kotlinSourceFile = file,
                        classpath = classpath.files,
                        downloadCacheDir = temporaryDir,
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

        // Compute which files changed / were removed.
        val allChanged = changedFiles(inputChanges)
        val allRemoved = removedFiles(inputChanges)

        val filesToProcess: Set<File> = if (inputChanges.isIncremental) {
            (allChanged - filesToSkip)
        } else {
            (parsedFiles.keys - filesToSkip)
        }
        val filesToRemove: Set<File> = allRemoved

        return FileSets(filesToProcess, filesToRemove, explicitLibraryPaths)
    }

    private fun changedFiles(inputChanges: InputChanges): Set<File> =
        if (inputChanges.isIncremental) {
            inputChanges.getFileChanges(sourceDirectories)
                .filter { it.changeType != ChangeType.REMOVED && it.file.extension == "kt" }
                .map { it.file }
                .toSet()
        } else {
            emptySet()
        }

    private fun removedFiles(inputChanges: InputChanges): Set<File> =
        if (inputChanges.isIncremental) {
            inputChanges.getFileChanges(sourceDirectories)
                .filter { it.changeType == ChangeType.REMOVED && it.file.extension == "kt" }
                .map { it.file }
                .toSet()
        } else {
            emptySet()
        }

    private fun generateLibraryResources(outDir: File, libraryOutputPaths: List<String>) {
        val libResDir = libraryResourcesDirectory.orNull?.asFile ?: return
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

    // ── Shared utilities ──────────────────────────────────────────────────────

    /**
     * Resolves the output file path relative to the output directory for the
     * given [sourceFile], stripping [rootNamespace] and replacing the `.kt` extension.
     */
    protected fun relativeOutputPath(sourceFile: File): String =
        resolveRelativePath(sourceFile, sourceDirectories.files, rootNamespace.get())
            .removeSuffix(".kt") + ".$outputFileExtension"

    companion object {
        /**
         * Resolve the path of [file] relative to one of the given [sourceDirs],
         * then strip the [rootNamespace] directory prefix from the front.
         *
         * Uses [File.invariantSeparatorsPath] so the result always uses `/` as the
         * separator regardless of the host OS.  Falls back to [File.name] when
         * [file] is not contained in any [sourceDirs].
         */
        fun resolveRelativePath(
            file: File,
            sourceDirs: Iterable<File>,
            rootNamespace: String = "",
        ): String {
            for (srcDir in sourceDirs) {
                if (file.startsWith(srcDir)) {
                    val relative = file.relativeTo(srcDir).invariantSeparatorsPath
                    if (rootNamespace.isNotEmpty()) {
                        val prefix = rootNamespace.replace('.', '/') + "/"
                        if (relative.startsWith(prefix)) return relative.removePrefix(prefix)
                    }
                    return relative
                }
            }
            return file.name
        }
    }
}
