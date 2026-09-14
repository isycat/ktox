package com.isycat.ktox.core

import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import org.jetbrains.kotlin.psi.KtFile
import java.io.File

/**
 * The language-agnostic half of a `dev` watch session: a long-lived transpile pipeline that
 * emits, batch after batch, EXACTLY what the build's transpile task emits.
 *
 * ## The parity argument
 * Every batch is a [KtoxTranspileRunner.run] — the same pipeline the build task runs, with the
 * same parameters — over this session's one persistent parser. Before each batch the parser is
 * returned to the state a fresh one would be in ([KotlinParser.restorePristine]: every tree the
 * previous batch lowered in place is re-parsed; [KotlinParser.forgetFile]: a deleted source
 * leaves the module). The runner then does what it does for the build's incremental run: parse
 * (memoized for the unchanged), extract library sources, detect companion libs, compare the
 * declaration shapes and re-emit EVERYTHING when they moved, transpile only the changed files
 * otherwise, gap-fill runtime libs, and sweep every output nothing accounts for. Nothing here
 * decides WHAT to emit; there is no second pipeline to drift.
 *
 * The parser stays alive for the session so its environment and classpath caches stay warm —
 * that, and not a private PSI cache, is where the loop's speed comes from.
 *
 * ## The initial build
 * [initialBuild] is the same incremental run with no changed files. Given the directory the build
 * task records its declaration shapes in ([Config.stateDir]), a session started right after that
 * task ran — or was restored from the build cache — finds the shapes current and re-emits nothing:
 * the staged tree IS the task's. Missing shapes, or an expected output that is not on disk,
 * re-emit everything.
 *
 * Language modules subclass this with their transpiler and their emission step (the one the
 * build's work action uses too).
 */
abstract class KtoxWatchSession(
    /** The language transpiler — owned by the session, closed with it. */
    val parser: KotlinParser,
    private val languageType: LanguageType,
    private val outputFileExtension: String,
    protected val config: Config,
) : AutoCloseable {
    class Config(
        val classpath: Set<File>,
        val sourceDirs: List<File>,
        /** Kotlin sources of local project dependencies — resolution context, never emitted. */
        val resolutionSourceDirs: List<File> = emptyList(),
        val outDir: File,
        /** Scratch space for library source downloads — the build task's temporary dir. */
        val scratchDir: File,
        /**
         * Where the declaration shapes live between batches. Hand the build task's own state dir here
         * ([com.isycat.ktox.core.gradle.KtoxTranspileTask.incrementalStateDirectory]) so a session and
         * the task continue each other's incremental state.
         */
        val stateDir: File = scratchDir,
        val rootNamespace: String = "",
        val includePackages: List<String> = emptyList(),
        val copyKtoxLib: Boolean = true,
        val treatAllAsLibrarySource: Boolean = false,
        val failOnUnsupported: Boolean = true,
        val excludeFileAnnotations: Set<String> = emptySet(),
        /** Output-relative paths the orphan sweep must keep — evaluated per batch. */
        val preserveOutputs: () -> Set<String> = { emptySet() },
        /**
         * Dependencies transpiled live by sibling sessions ([KtoxLibraryOverlay]) — evaluated per
         * batch, so a dependency's current tree and index are what this session extracts and
         * resolves against, never its stale classpath artifact.
         */
        val libraryOverlays: () -> List<KtoxLibraryOverlay> = { emptyList() },
        val log: (String) -> Unit = {},
    )

    /** What one batch did to [Config.outDir]. */
    class BatchResult(
        /** Sources the batch transpiled (all of them when the declaration shapes changed). */
        val processed: Set<File>,
        /** Output files the batch wrote. */
        val written: Set<File>,
        /** Output files the batch deleted (a source removed, or one that now emits nothing). */
        val deleted: Set<File>,
        /** Whether the batch re-emitted the whole module (nothing recorded to be incremental against). */
        val reemittedAll: Boolean,
        /** Unchanged sources re-emitted because a changed declaration name reaches them. */
        val affected: Set<File> = emptySet(),
    )

    /** Output files (written, deleted) of one language emission step. */
    class StepResult(
        val written: List<File>,
        val deleted: List<File>,
    )

    // ── Language hooks ─────────────────────────────────────────────────────

    protected abstract fun detectCompanionLibs(parsedFiles: Collection<KtFile>): Set<String>

    protected open fun detectDeployedLibs(outDir: File): Set<String> = emptySet()

    /** The language emission step — the same one the build's work action runs. */
    protected abstract fun transpile(
        parsedFiles: Map<File, KtFile>,
        filesToProcess: Set<File>,
        incremental: Boolean,
        libraryOverlays: List<KtoxLibraryOverlay>,
    ): StepResult

    // ── Public API ─────────────────────────────────────────────────────────

    /**
     * Parse everything and bring [Config.outDir] up to date — a full emission unless the shapes
     * recorded in [Config.stateDir] are current and every expected output exists.
     */
    fun initialBuild(): BatchResult {
        parser.restorePristine()
        if (!expectedOutputsPresent()) KtoxDeclarationShapes.fileIn(config.stateDir).delete()
        return runBatch(changed = emptySet(), removed = emptySet())
    }

    /**
     * Re-emit after [changed] were created/modified and [deleted] removed (source files; resolution
     * sources and files outside this session's roots are tolerated and ignored where irrelevant).
     */
    fun onBatch(
        changed: Set<File>,
        deleted: Set<File>,
    ): BatchResult {
        // A source that vanished without its own event — its whole directory was deleted, or the
        // watcher overflowed — is a deletion all the same.
        val vanished =
            parser.parsedFiles().keys.map(::File).filter { !it.isFile && (isSource(it) || isResolutionSource(it)) }
        // A batch that FAILED keeps its changes: the next batch must still emit them, or a fixed
        // typo re-emits only itself and everything the failed batch touched stays stale.
        val allDeleted = (pendingDeleted + deleted + vanished).filterTo(LinkedHashSet()) { !it.isFile }
        val allChanged = (pendingChanged + changed).filterTo(LinkedHashSet()) { it.isFile && it !in allDeleted }
        pendingDeleted.clear()
        pendingDeleted += allDeleted
        pendingChanged.clear()
        pendingChanged += allChanged
        for (file in allDeleted) parser.forgetFile(file)
        parser.restorePristine()
        val result =
            runBatch(
                changed = allChanged.filter { it.extension == "kt" && (isSource(it) || isResolutionSource(it)) }.toSet(),
                removed = allDeleted.filter { it.extension == "kt" && isSource(it) }.toSet(),
            )
        pendingChanged.clear()
        pendingDeleted.clear()
        return result
    }

    /**
     * Brings the output up to date with the disk without knowing what changed — for a watcher that
     * lost events (an overflow, a branch switch): every source whose content differs from its last
     * parse, every new source, every vanished one.
     */
    fun rescan(): BatchResult {
        val snapshot = parser.parsedSnapshot()
        val onDisk = collectKtFiles(config.sourceDirs + config.resolutionSourceDirs)
        val changed =
            onDisk.filterTo(LinkedHashSet()) { file ->
                val recorded = snapshot[file.absolutePath] ?: return@filterTo true
                runCatching { KotlinParser.sourceFileHash(file) }.getOrNull() != recorded
            }
        return onBatch(changed, emptySet())
    }

    private val pendingChanged = LinkedHashSet<File>()
    private val pendingDeleted = LinkedHashSet<File>()

    /** This session's output tree. */
    val outDir: File get() = config.outDir

    /** This session's source roots. */
    val sourceDirs: List<File> get() = config.sourceDirs

    /** Whether [file] lies under one of this session's source roots. */
    fun isSource(file: File): Boolean = config.sourceDirs.any { file.startsWith(it) }

    /** Whether [file] lies under one of this session's resolution-only roots. */
    fun isResolutionSource(file: File): Boolean = config.resolutionSourceDirs.any { file.startsWith(it) }

    /** The output file a source emits to (whether or not it exists, or would emit at all). */
    fun outputFileFor(sourceFile: File): File =
        File(config.outDir, outputRelativePath(sourceFile))

    /** Output-relative path (forward slashes) of [sourceFile]'s output. */
    fun outputRelativePath(sourceFile: File): String =
        com.isycat.ktox.core.KtoxOutputPaths.resolveRelativePath(sourceFile, config.sourceDirs, config.rootNamespace)
            .removeSuffix(".kt") + ".$outputFileExtension"

    /** (source file → latest parse) of every source and resolution file the session has parsed. */
    fun parsedFiles(): Map<File, KtFile> = parser.parsedFiles().mapKeys { File(it.key) }

    /**
     * Declaration FQN → output-relative path (no extension) for every source this session emits
     * — what the build writes into a library's symbol-index descriptor. With [asLibraryOverlay],
     * a consumer session resolves this module's declarations against the session's CURRENT
     * state instead of the descriptor its stale jar carries.
     */
    fun librarySymbolIndex(): Map<String, String> {
        val index = HashMap<String, String>()
        for ((file, ktFile) in parsedFiles()) {
            if (!isSource(file) || isResolutionSource(file)) continue
            if (KtoxTranspileRunner.isExcludedByFileAnnotation(ktFile, config.excludeFileAnnotations)) continue
            val requirePath = outputRelativePath(file).substringBeforeLast('.')
            val pkg = ktFile.packageFqName.asString()
            for (decl in ktFile.declarations) {
                val name = (decl as? org.jetbrains.kotlin.psi.KtNamedDeclaration)?.name ?: continue
                index[if (pkg.isEmpty()) name else "$pkg.$name"] = requirePath
            }
        }
        return index
    }

    /** This session as a live overlay of the dependency artifact [classpathEntries] a consumer sees. */
    fun asLibraryOverlay(classpathEntries: Set<File>): KtoxLibraryOverlay =
        KtoxLibraryOverlay(classpathEntries, config.outDir, librarySymbolIndex())

    /** See [KtoxSourceClosure.dependencies] — over this session's parsed files. */
    fun dependencyClosure(
        seeds: Collection<File>,
        seedImports: Collection<String> = emptyList(),
        seedNames: Collection<String> = emptyList(),
    ): Set<File> = KtoxSourceClosure.dependencies(parsedFiles(), seeds, seedImports, seedNames)

    override fun close() = parser.close()

    // ── The batch ──────────────────────────────────────────────────────────

    private fun runBatch(
        changed: Set<File>,
        removed: Set<File>,
    ): BatchResult {
        val sources = collectKtFiles(config.sourceDirs)
        val overlays = config.libraryOverlays()
        var step: StepResult? = null
        var processed: Set<File> = emptySet()
        var reemittedAll = false
        val report = KtoxTranspileRunner.run(
            KtoxTranspileRunner.Params(
                allSourceFiles = sources,
                changedFiles = changed.filter { it.isFile }.toSet(),
                removedFiles = removed,
                incremental = true,
                classpath = config.classpath,
                sourceDirs = config.sourceDirs.toSet(),
                resolutionOnlySources = config.resolutionSourceDirs.toSet(),
                outDir = config.outDir,
                libResDir = null,
                rootNamespace = config.rootNamespace,
                includePackages = config.includePackages,
                copyKtoxLib = config.copyKtoxLib,
                languageId = languageType.id,
                outputFileExtension = outputFileExtension,
                temporaryDir = config.scratchDir,
                stateDir = config.stateDir,
                treatAllAsLibrarySource = config.treatAllAsLibrarySource,
                failOnUnsupported = config.failOnUnsupported,
                excludeFileAnnotations = config.excludeFileAnnotations,
                preserveOutputs = config.preserveOutputs(),
                detectCompanionLibs = ::detectCompanionLibs,
                detectDeployedLibs = ::detectDeployedLibs,
                libraryOverlays = overlays,
                reemitPolicy = KtoxTranspileRunner.ReemitPolicy.AFFECTED,
            ),
            parser,
        ) { parsedFiles, filesToProcess ->
            processed = filesToProcess
            if (filesToProcess.isNotEmpty()) {
                // A whole-module run is a full run to the step (a consolidated source map etc.).
                val wholeModule = filesToProcess.size >= parsedFiles.keys.count { isSource(it) && !isResolutionSource(it) }
                step = transpile(parsedFiles, filesToProcess, incremental = !wholeModule, libraryOverlays = overlays)
            }
        }
        reemittedAll = !report.incremental
        val result = step
        return BatchResult(
            processed = processed,
            written = result?.written?.toSet() ?: emptySet(),
            deleted = (result?.deleted.orEmpty() + removed.map(::outputFileFor)).toSet(),
            reemittedAll = reemittedAll,
            affected = report.affected,
        )
    }

    /** False when a source that emits has no output on disk — the staged tree cannot be trusted. */
    private fun expectedOutputsPresent(): Boolean {
        val parsed = parsedFiles()
        for (source in collectKtFiles(config.sourceDirs)) {
            val ktFile = parsed[source] ?: parser.parseFile(source)
            if (KtoxTranspileRunner.isExcludedByFileAnnotation(ktFile, config.excludeFileAnnotations)) continue
            if (config.includePackages.isNotEmpty() &&
                config.includePackages.none { ktFile.packageFqName.asString().startsWith(it) }
            ) {
                continue
            }
            val libSources = ktFile.ktoxLibrarySources()
            if (libSources.isNotEmpty() && (
                    libSources.none { it.first == languageType.id } ||
                        libSources.any { it.first == languageType.id && it.second.isNotEmpty() }
                )
            ) {
                continue
            }
            // A source whose emission is legitimately empty has no output either — only a
            // non-empty, non-blank-emitting source is evidence. Declarations decide that.
            if (ktFile.declarations.isEmpty()) continue
            if (!outputFileFor(source).isFile) return false
        }
        return true
    }

    private fun collectKtFiles(dirs: Collection<File>): Set<File> =
        dirs
            .filter { it.isDirectory }
            .flatMapTo(LinkedHashSet()) { dir -> dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }
}
