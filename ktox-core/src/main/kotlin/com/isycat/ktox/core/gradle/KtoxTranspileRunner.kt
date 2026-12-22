package com.isycat.ktox.core.gradle

import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.core.KotlinParser
import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.ktoxLibrarySources
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import java.io.File

/**
 * Shared transpilation pipeline used by all ktox language work actions.
 *
 * ## Design overview
 *
 * This object is intentionally **not** a Gradle task or work action — it is a
 * plain utility that encapsulates the common pipeline logic shared by every
 * language transpiler:
 *
 * 1. **Library-source extraction** — copies pre-translated target-language
 *    files out of dependency JARs (those that bundle a
 *    `META-INF/ktox-<lang>-library.properties` descriptor).
 * 2. **`@KtoxLibrarySource` annotation handling** — for each Kotlin source file
 *    annotated with `@KtoxLibrarySource`:
 *    - `source = ""` (auto-transpile): the file is passed through to the
 *      language-specific `doTranspile` callback unchanged.
 *    - `source = "path/or/url"` (explicit): the specified file is copied to the
 *      output directory directly; the Kotlin file is skipped during transpilation.
 * 3. **Language-specific transpilation** — delegates to the `doTranspile`
 *    lambda provided by the calling [WorkAction][org.gradle.workers.WorkAction].
 * 4. **Library descriptor generation** — writes a
 *    `META-INF/ktox-<lang>-library.properties` file into
 *    [Params.libResDir] so consuming projects can locate the output sources.
 *
 * ## Why this must run inside a Worker
 *
 * Because `kotlin-compiler-embeddable` (KCE) is declared `compileOnly` in every
 * ktox plugin module, it is absent from the plugin's runtime classloader.  This
 * class references PSI types indirectly (via `KotlinParser`) and therefore must
 * run in a classloader-isolated Gradle worker whose classpath includes KCE (see
 * [KtoxPluginSupport.wireWorkerClasspath]).  Placing the shared logic in
 * `ktox-core.jar` makes it available to every language worker automatically via
 * transitive classpath resolution — no per-language duplication needed.
 */
object KtoxTranspileRunner {
    private val logger = com.isycat.ktox.core.KtoxLog

    /**
     * Plain-Java parameters struct that mirrors [KtoxTranspileWorkParameters].
     *
     * Using plain `java.io.File` / primitive types (rather than Gradle providers)
     * means [KtoxTranspileRunner] has no hard Gradle API dependency at
     * call-sites and can be unit-tested without a Gradle project context.
     *
     * @param allSourceFiles   Every `.kt` file found under the source directories.
     * @param changedFiles     Subset of [allSourceFiles] that changed since the last
     *                         build (empty for a full rebuild).
     * @param removedFiles     Source files deleted since the last build
     *                         (empty for a full rebuild).
     * @param incremental      `true` when Gradle is performing an incremental build.
     * @param classpath        The compile classpath of the consuming project; forwarded
     *                         to the language transpiler for symbol resolution.
     * @param sourceDirs       Source root directories; used to compute relative output
     *                         paths that mirror the source package structure.
     * @param outDir           Root of the transpiled output tree.
     * @param libResDir        Directory for the auto-generated library descriptor and
     *                         copied library sources; `null` when library-source
     *                         generation is not configured.
     * @param rootNamespace    Kotlin package prefix to strip from output paths
     *                         (e.g. `"com.example"` → `subpkg/Foo.lua` instead of
     *                         `com/example/subpkg/Foo.lua`).
     * @param includePackages  When non-empty, only files whose declared package starts
     *                         with one of these prefixes are passed to [doTranspile].
     *                         Empty list means "transpile everything."
     * @param copyKtoxLib      When `true`, copies `ktox-lib.<outputFileExtension>` from
     *                         the worker classloader into [outDir] (on full builds, or
     *                         on incremental builds if the file is absent).  No-op when
     *                         the resource does not exist (e.g. JS has no `ktox-lib.js`).
     * @param languageId       Language identifier string matching [LanguageType.id]
     *                         (e.g. `"lua"`, `"js"`, `"cpp"`).
     * @param outputFileExtension File extension of generated output files.
     * @param temporaryDir     Scratch space for downloaded library sources; maps to
     *                         [org.gradle.api.Task.getTemporaryDir].
     * @param stateDir         Where the incremental state — the declaration shapes the next run
     *                         compares against — lives between runs; maps to
     *                         [KtoxTranspileTask.incrementalStateDirectory].
     */
    data class Params(
        val allSourceFiles: Set<File>,
        val changedFiles: Set<File>,
        val removedFiles: Set<File>,
        val incremental: Boolean,
        val classpath: Set<File>,
        val sourceDirs: Set<File>,
        /** Kotlin sources of local project dependencies — parsed into the RESOLUTION context
         * (receiver typing, @NativeName/accessor decisions) but never transpiled or swept. */
        val resolutionOnlySources: Set<File> = emptySet(),
        val outDir: File,
        val libResDir: File?,
        val rootNamespace: String,
        val includePackages: List<String>,
        val copyKtoxLib: Boolean,
        val languageId: String,
        val outputFileExtension: String,
        val temporaryDir: File,
        val stateDir: File = temporaryDir,
        /**
         * When `true`, every transpiled file is treated as a library source and
         * bundled in the output JAR descriptor automatically.  Ignores any
         * `@KtoxLibrarySource` annotations on individual files.
         * Defaults to `false`.
         */
        val treatAllAsLibrarySource: Boolean = false,
        /**
         * When `true` (the default), unsupported Kotlin constructs throw
         * [com.isycat.ktox.core.KtoxUnsupportedException] instead of emitting a
         * comment or runtime-error call in the transpiled output.
         */
        val failOnUnsupported: Boolean = true,
        /**
         * File-level marker annotations that EXCLUDE a file from transpilation (build-time
         * data files, e.g. `@file:KvSource`). Enforced here in the runner so every language
         * gets the same behavior, and so the ORPHAN SWEEP knows the file has no output.
         */
        val excludeFileAnnotations: Set<String> = emptySet(),
        /**
         * Output-relative paths (forward slashes) the orphan sweep must never delete —
         * files other tooling legitimately generates into the output directory.
         */
        val preserveOutputs: Set<String> = emptySet(),
        /**
         * Language-specific companion-library detector.  Called with the full set of
         * parsed [KtFile] objects when [copyKtoxLib] is `true`; should return the base
         * names (without extension) of any companion stdlib files that are needed by the
         * source (e.g. `"ktox_sequence"`).  The runner copies each returned file from
         * the worker classloader into [outDir].
         *
         * Defaults to returning an empty set (no companion libs).
         */
        val detectCompanionLibs: (Collection<KtFile>) -> Set<String> = { emptySet() },
        /**
         * What the target takes of the standard library written in Kotlin ([com.isycat.ktox.core.KtoxKotlinRuntime]),
         * which the parser declares in the files that name it. A parser is shared by the targets that take the same.
         */
        val kotlinRuntime: com.isycat.ktox.core.KtoxKotlinRuntime = com.isycat.ktox.core.KtoxKotlinRuntime.NONE,
        /**
         * Language-specific detector for runtime libs referenced by the *deployed output*
         * rather than by the module's own Kotlin sources.  Called with [outDir] after
         * transpilation (so it can scan both transpiled files and library sources extracted
         * from dependency JARs in step 1) when [copyKtoxLib] is `true`.  Should return the
         * base names (without extension) of any runtime libs the deployed code requires
         * (e.g. a `:shared` module's transpiled output that calls `ktox_require("ktox_sequence")`
         * even when the current module's `.kt` sources use no sequences).  The runner copies
         * each returned lib that is not already present in [outDir].
         *
         * Defaults to returning an empty set.
         */
        val detectDeployedLibs: (File) -> Set<String> = { emptySet() },
        /**
         * Dependencies whose transpiled output is produced live beside this run (a `dev` session
         * over their sources) — see [com.isycat.ktox.core.KtoxLibraryOverlay]. Their classpath
         * artifacts are skipped by extraction; their current output trees are deployed instead.
         */
        val libraryOverlays: List<com.isycat.ktox.core.KtoxLibraryOverlay> = emptyList(),
        /** What an incremental run re-emits when declaration shapes moved — see [ReemitPolicy]. */
        val reemitPolicy: ReemitPolicy = ReemitPolicy.ALL_ON_SHAPE_CHANGE,
    )

    /** What an incremental run re-emits beyond the changed files when declaration shapes moved. */
    enum class ReemitPolicy {
        /** The whole module — the conservative build default. */
        ALL_ON_SHAPE_CHANGE,

        /** Only the files the changed names can reach ([com.isycat.ktox.core.KtoxAffectedFiles]). */
        AFFECTED,
    }

    /** What a run decided. */
    class RunReport(
        /** False when the run re-emitted the whole module (no recorded shapes, a full build, ALL policy). */
        val incremental: Boolean,
        /** Unchanged sources re-emitted because a changed name reaches them. */
        val affected: Set<File>,
        /** The changed declaration names, after propagation. */
        val changedNames: Set<String>,
    )

    /**
     * Executes the full ktox transpilation pipeline.
     *
     * The four-step pipeline (JAR extraction → annotation scan → transpilation →
     * descriptor generation) is described in the class-level KDoc above.
     * Stale output-file deletion (for removed Kotlin sources) is also handled
     * here, so language [WorkAction][org.gradle.workers.WorkAction] implementations
     * do not need to repeat that logic.
     *
     * @param params       Common inputs; use [KtoxTranspileWorkParameters.toRunnerParams]
     *                     to construct this from a Gradle [WorkParameters] object.
     * @param doTranspile  Language-specific transpilation callback.
     *   - `parsedFiles`   — every source file pre-parsed into a [KtFile]; pass to
     *     the transpiler so files are parsed only once.
     *   - `filesToProcess` — the subset of sources that need to be (re-)transpiled
     *     this run (all files on a full build; only changed files incrementally).
     */
    fun run(
        params: Params,
        doTranspile: (parsedFiles: Map<File, KtFile>, filesToProcess: Set<File>) -> Unit,
    ): RunReport = run(params, parser = null, doTranspile)

    /**
     * [run] over a CALLER-OWNED [parser] — the `dev` watch sessions' face. The session keeps one
     * parser (its environment and classpath caches warm) for its whole life and hands it in for
     * every batch; the runner then parses through it and never closes it. The caller is
     * responsible for the parser holding only PRISTINE trees when it arrives
     * ([KotlinParser.restorePristine]) and for forgetting deleted sources
     * ([KotlinParser.forgetFile]) — with those two, a batch here is the very run the build's
     * incremental task performs: every unchanged file pristine, the K1 module over pristine
     * declarations, only the changed files (or all, when their shapes moved) lowered and emitted.
     */
    fun run(
        params: Params,
        parser: KotlinParser?,
        doTranspile: (parsedFiles: Map<File, KtFile>, filesToProcess: Set<File>) -> Unit,
    ): RunReport {
        val outDir = params.outDir
        outDir.mkdirs()

        val languageType = LanguageType(params.languageId)
        val allKtFiles = params.allSourceFiles.filter { it.isFile && it.extension == "kt" }.toSet()

        // Step 0 — Runtime library copy.
        // When copyKtoxLib is true, copy `ktox-lib.<ext>` from the worker's
        // classloader into the output directory.  This is done on every full build
        // and on incremental builds when the file is absent (e.g. after a clean).
        // The resource is loaded from the worker classloader which has all ktox
        // plugin JARs on its classpath (assembled by KtoxPluginSupport.wireWorkerClasspath).
        // For languages that ship no runtime lib the getResourceAsStream call returns
        // null and the whole expression is a no-op.
        if (params.copyKtoxLib) {
            val libFileName = "ktox-lib.${params.outputFileExtension}"
            val libOutFile = File(outDir, libFileName)
            if (!params.incremental || !libOutFile.exists()) {
                KtoxTranspileRunner::class.java.classLoader
                    .getResourceAsStream(libFileName)
                    ?.use { stream -> libOutFile.outputStream().use { stream.copyTo(it) } }
            }
        }

        val resolutionKtFiles =
            params.resolutionOnlySources
                .flatMap { root -> if (root.isDirectory) root.walkTopDown().toList() else listOf(root) }
                .filter { it.isFile && it.extension == "kt" }
                .toSet() - allKtFiles
        val snapshotFiles = allKtFiles + resolutionKtFiles

        // WARM SESSION (#44): the parser — with its parsed PSI, lowered trees, and the K1
        // analysis session — is pooled per classpath and reused while every previously
        // parsed source is unchanged on disk. A repeat run over unchanged sources then
        // skips parsing, the K1 prime, and lowering entirely; the shared module's second
        // language rides the first one's session. Any source drift builds a fresh parser
        // (all-or-nothing — see KtoxWarmPool's correctness notes).
        val parserKey =
            "runner|${com.isycat.ktox.core.KtoxWarmPool.classpathSignature(params.classpath)}|${params.kotlinRuntime.signature}"
        val ownedParser = parser
        val parser =
            ownedParser
                ?: com.isycat.ktox.core.KtoxWarmPool.acquire(parserKey, snapshotFiles) {
                    // Stable jar copies: a pooled parser must never pin a dependency project's
                    // build/libs jar (its clean would fail on Windows).
                    KotlinParser(com.isycat.ktox.core.KtoxWarmPool.stableClasspath(params.classpath), params.kotlinRuntime)
                }
        try {
            // Parse every source file up-front so later steps can reuse the same
            // KtFile instances without redundant disk I/O or repeated parsing.
            val parsedFiles =
                com.isycat.ktox.core.KtoxTiming.measure("parse (${allKtFiles.size}+${resolutionKtFiles.size} files)") {
                    snapshotFiles.associateWith { parser.parseFile(it) }
                }

            // Step 0.5 — Companion stdlib libs copy.
            // Called after parsing so detectCompanionLibs can inspect file content.
            // On full builds, always overwrite so an updated lib is deployed;
            // on incremental builds, copy only when the file is absent (e.g. first
            // use of sequenceOf after a previous build that did not need it).
            val runtimeLibNames = mutableSetOf<String>()
            if (params.copyKtoxLib) {
                val neededLibs = params.detectCompanionLibs(parsedFiles.values)
                runtimeLibNames += neededLibs
                val ext = params.outputFileExtension
                for (lib in neededLibs) {
                    // On full builds always overwrite so an updated lib is deployed;
                    // on incremental builds copy only when absent.
                    copyRuntimeLib(lib, ext, outDir, overwrite = !params.incremental)
                }
            }

            // Step 1 — JAR extraction.
            // Copies target-language source files bundled in dependency JARs that
            // carry a META-INF/ktox-<lang>-library.properties descriptor.  Runs on
            // every build; on incremental runs, existing files are preserved so only
            // files that are absent (e.g. a newly added dependency or partially cleaned
            // output) are extracted.
            // A dependency with a live overlay is NOT read from its (stale) artifact: its current
            // output tree is deployed in the artifact's place, content-compared.
            val extractedLibraryPaths =
                KtoxLibrarySources.copyFromJars(
                    languageType,
                    // The runtime library the parser took is deployed as every library on the classpath is.
                    com.isycat.ktox.core.KtoxLibraryOverlay.classpathWithout(params.classpath, params.libraryOverlays) +
                        parser.kotlinRuntime.libraryRoots,
                    outDir,
                    overwrite = !params.incremental,
                ) + params.libraryOverlays.flatMap { it.deployInto(outDir, params.outputFileExtension) }

            // Step 2 — @KtoxLibrarySource annotation handling.
            // Scans every parsed KtFile for @KtoxLibrarySource annotations:
            //   - explicit source (source = "...") → copy the specified file,
            //     exclude the Kotlin source from the doTranspile set.
            //   - auto-transpile (source = "") → include in the doTranspile set
            //     as normal, but also register the output path in the library
            //     descriptor so consuming projects can find it.
            // Step 1.5 — DECLARATION-SHAPE check.
            // What a file emits depends on declarations it can SEE, so a change in one file can
            // change the correct output of files nobody touched — and an incremental run that
            // re-emits only the changed file leaves the rest calling an API that no longer
            // exists, silently. Shapes are hashed; when they move, everything is re-emitted.
            // Editing a function BODY leaves the hash alone, which is the case the incremental
            // path is for. See KtoxApiSignature.
            val ownDeclarations: Set<String> =
                allKtFiles.flatMapTo(HashSet()) { file ->
                    val ktFile = parsedFiles.getValue(file)
                    val pkg = ktFile.packageFqName.asString()
                    ktFile.declarations.mapNotNull { decl ->
                        (decl as? KtNamedDeclaration)?.name?.let { if (pkg.isEmpty()) it else "$pkg.$it" }
                    }
                }
            val shapes =
                com.isycat.ktox.core.KtoxDeclarationShapes.of(parsedFiles) { file, ktFile ->
                    if (file in resolutionKtFiles) {
                        "resolution:" + ktFile.packageFqName.asString() + "/" + file.name
                    } else {
                        relativeOutputPath(file, params)
                    }
                }.withLibraryIndex(
                    // The SAME library index in the build and in dev: read off the classpath artifacts, with a
                    // live overlay's index layered over its artifact's. Recording only the overlays made every
                    // dev session start by "changing" every library symbol — and re-emit whatever mentions one.
                    // The module's own declarations are its sources' (see the language steps): a library
                    // module reads its own previous build's index off its classes dir.
                    com.isycat.ktox.core.KtoxLibraryOverlay
                        .symbolIndex(languageType, params.classpath, params.libraryOverlays)
                        .filterKeys { it !in ownDeclarations },
                )
            val shapeIds = parsedFiles.keys.associateWith { file ->
                if (file in resolutionKtFiles) {
                    "resolution:" + parsedFiles.getValue(file).packageFqName.asString() + "/" + file.name
                } else {
                    relativeOutputPath(file, params)
                }
            }
            val recorded = if (params.incremental) com.isycat.ktox.core.KtoxDeclarationShapes.read(params.stateDir) else null
            var runIncremental = params.incremental
            var affected: Set<File> = emptySet()
            // The files whose own analysis the change can reach, resolution context included.
            var reached: Set<File> = params.changedFiles
            var changedNames: Set<String> = emptySet()
            if (params.incremental && recorded == null) {
                runIncremental = false
                logger.lifecycle("[ktox] no recorded declaration shapes — re-emitting all ${allKtFiles.size} files")
            } else if (recorded != null && recorded.moduleHash != shapes.moduleHash) {
                when (params.reemitPolicy) {
                    ReemitPolicy.ALL_ON_SHAPE_CHANGE -> {
                        runIncremental = false
                        logger.lifecycle("[ktox] declaration shapes changed — re-emitting all ${allKtFiles.size} files")
                    }

                    ReemitPolicy.AFFECTED -> {
                        val result =
                            com.isycat.ktox.core.KtoxAffectedFiles.compute(
                                changes = com.isycat.ktox.core.KtoxDeclarationShapes.changes(recorded, shapes),
                                files = parsedFiles,
                                shapes = shapeIds.mapValues { (_, id) -> shapes.files.getValue(id) },
                            )
                        changedNames = result.names
                        reached = params.changedFiles + result.affected
                        affected = result.affected.filterTo(LinkedHashSet()) { it in allKtFiles } - params.changedFiles
                    }
                }
            }
            val effectiveParams =
                when {
                    !runIncremental -> params.copy(incremental = false)
                    affected.isNotEmpty() -> params.copy(changedFiles = params.changedFiles + affected)
                    else -> params
                }

            val (rawFilesToProcess, filesToRemove, explicitLibraryPaths) =
                prepareFileSets(effectiveParams, parsedFiles, outDir, languageType)
            // Resolution-only sources are CONTEXT, never transpile candidates.
            val filesToProcess = rawFilesToProcess - resolutionKtFiles

            // Step 2.5 — Stale output-file deletion.
            // Delete output files whose Kotlin sources were removed since the last
            // build.  This is purely mechanical (rename .kt → .<ext>) and identical
            // for every language, so it lives here rather than in each WorkAction.
            for (removed in filesToRemove) {
                val relativePath =
                    com.isycat.ktox.core.KtoxOutputPaths.resolveRelativePath(
                        removed,
                        params.sourceDirs,
                        params.rootNamespace,
                    )
                val staleFile =
                    File(
                        outDir,
                        relativePath.removeSuffix(".kt") + ".${params.outputFileExtension}",
                    )
                if (staleFile.exists() && !staleFile.delete()) {
                    logger.warn("[ktox] Failed to delete stale output file: ${staleFile.absolutePath}")
                }
            }

            // Step 2.6 — includePackages filter.
            // When the filter list is non-empty, only files whose declared package
            // starts with one of the listed prefixes are passed to doTranspile.
            // This is identical across all languages so it belongs here in the runner.
            val packageFiltered: Set<File> =
                if (params.includePackages.isEmpty()) {
                    filesToProcess
                } else {
                    filesToProcess.filterTo(mutableSetOf()) { file ->
                        val pkg = parsedFiles[file]?.packageFqName?.asString() ?: ""
                        params.includePackages.any { pkg.startsWith(it) }
                    }
                }
            // Step 2.7 — excludeFileAnnotations filter (language-agnostic, so it lives here):
            // a file whose header carries a configured marker annotation is build-time DATA,
            // not runtime code — no output is generated for it.
            val filteredFilesToProcess: Set<File> =
                if (params.excludeFileAnnotations.isEmpty()) {
                    packageFiltered
                } else {
                    packageFiltered.filterTo(mutableSetOf()) { file ->
                        !isExcludedByFileAnnotation(parsedFiles[file], params.excludeFileAnnotations)
                    }
                }

            // Step 2.8 — what the untouched files are known to use of the Kotlin runtime, which saves their analysis.
            val sourceHashes = parser.parsedSnapshot()
            val recordedUses =
                if (runIncremental) com.isycat.ktox.core.KtoxRuntimeUses.read(params.stateDir) else emptyMap()
            for ((file, ktFile) in parsedFiles) {
                if (file in reached) continue
                val uses = recordedUses[shapeIds.getValue(file)] ?: continue
                if (uses.sourceHash == sourceHashes[file.absolutePath]) {
                    com.isycat.ktox.core.KtoxKotlinRuntime.recall(ktFile, uses.functions)
                }
            }

            // Step 3 — Language-specific transpilation.
            // Delegated to the WorkAction via the doTranspile lambda so that each
            // language can apply its own transpiler, symbol index, and options.
            com.isycat.ktox.core.KtoxTiming.measure("transpile (${filteredFilesToProcess.size} files)") {
                doTranspile(parsedFiles, filteredFilesToProcess)
            }

            // Recorded only after a successful emission: a run that threw must not convince the
            // next one that the tree on disk matches these shapes.
            com.isycat.ktox.core.KtoxDeclarationShapes.write(params.stateDir, shapes)
            // A run that emitted nothing settled nothing, and what was known still holds of the files it left alone.
            com.isycat.ktox.core.KtoxRuntimeUses.write(
                params.stateDir,
                recordedUses.filterKeys { it in shapeIds.values } +
                    com.isycat.ktox.core.KtoxRuntimeUses.of(parsedFiles, shapeIds, sourceHashes),
            )

            // Step 3.5 — Runtime libs required by the deployed output.
            // Companion-lib detection (step 0.5) only sees the current module's `.kt`
            // sources, so a runtime lib required solely by library `.lua`/etc. extracted
            // from dependency JARs (step 1) or by another module's transpiled output would
            // never be deployed.  Scan the deployed output and copy any referenced runtime
            // lib that is not already present (gap-fill only — step 0.5 already deployed
            // fresh copies of libs the module's own sources need).
            if (params.copyKtoxLib) {
                val ext = params.outputFileExtension
                for (lib in params.detectDeployedLibs(outDir)) {
                    runtimeLibNames += lib
                    copyRuntimeLib(lib, ext, outDir, overwrite = false)
                }
            }

            // Step 4 — Library descriptor generation.
            // When treatAllAsLibrarySource is true (shared modules), EVERY eligible source
            // becomes a library source automatically — computed over the FULL source set, never
            // this run's incremental subset: an incremental run touching one file used to
            // regenerate the descriptor with ONLY that file, silently truncating the library
            // (consumers then extract — and orphan-sweep — against the truncated listing).
            // Otherwise, fall back to the annotation-based scan.
            val autoTranspilePaths =
                if (params.treatAllAsLibrarySource) {
                    parsedFiles.keys
                        .filter { file ->
                            val ktFile = parsedFiles.getValue(file)
                            (
                                params.includePackages.isEmpty() ||
                                    params.includePackages.any { ktFile.packageFqName.asString().startsWith(it) }
                            ) &&
                                !isExcludedByFileAnnotation(ktFile, params.excludeFileAnnotations)
                        }.map { file -> relativeOutputPath(file, params) }
                } else {
                    parsedFiles
                        .filterValues { ktFile ->
                            ktFile.ktoxLibrarySources().any { it.first == languageType.id && it.second.isEmpty() }
                        }.keys
                        .map { file -> relativeOutputPath(file, params) }
                }

            val allLibraryPaths = explicitLibraryPaths + autoTranspilePaths
            if (allLibraryPaths.isNotEmpty()) {
                val fqnIndex = buildLibraryFqnIndex(parsedFiles, allLibraryPaths, params)
                generateLibraryResources(outDir, allLibraryPaths, languageType, params.libResDir, fqnIndex)
            }

            // Step 5 — Orphan sweep (the accuracy guarantee).
            // Every step that legitimately writes *.<ext> into outDir has run; any remaining
            // *.<ext> nothing accounts for is a STALE artifact — a deleted/renamed source, a
            // branch switch, an annotation newly excluding a file. Step 2.5 handles the cases
            // Gradle REPORTS; this sweep guarantees the rest, every single run. Deploy tasks
            // use Sync semantics, so a clean output dir guarantees a clean live addon.
            val keep = mutableSetOf<String>()
            val ext = params.outputFileExtension
            if (params.copyKtoxLib) keep += "ktox-lib.$ext"
            keep += runtimeLibNames.map { "$it.$ext" }
            keep += extractedLibraryPaths
            keep += explicitLibraryPaths
            keep += params.preserveOutputs
            // Sources that WOULD emit on a full build (independent of this run's incremental
            // subset): everything else with the extension is stale.
            for ((file, ktFile) in parsedFiles) {
                if (file in resolutionKtFiles) continue
                val libSources = ktFile.ktoxLibrarySources()
                val excludedByLanguage =
                    libSources.isNotEmpty() && libSources.none { it.first == languageType.id }
                val explicitLibrary = libSources.any { it.first == languageType.id && it.second.isNotEmpty() }
                if (excludedByLanguage || explicitLibrary) continue
                if (params.includePackages.isNotEmpty() &&
                    params.includePackages.none { ktFile.packageFqName.asString().startsWith(it) }
                ) {
                    continue
                }
                if (isExcludedByFileAnnotation(ktFile, params.excludeFileAnnotations)) continue
                keep += relativeOutputPath(file, params)
            }
            sweepStaleOutputs(outDir, ext, keep)
            return RunReport(incremental = runIncremental, affected = affected, changedNames = changedNames)
        } finally {
            if (ownedParser == null) com.isycat.ktox.core.KtoxWarmPool.release(parser)
        }
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    /** Whether [ktFile]'s header carries any of the configured exclusion marker annotations. */
    fun isExcludedByFileAnnotation(
        ktFile: KtFile?,
        excludeFileAnnotations: Set<String>,
    ): Boolean =
        excludeFileAnnotations.isNotEmpty() &&
            ktFile
                ?.fileAnnotationList
                ?.annotationEntries
                ?.any { it.shortName?.asString() in excludeFileAnnotations } == true

    /**
     * Deletes every `*.[ext]` under [outDir] whose output-relative path (forward slashes) is
     * not in [keepRelativePaths], then removes emptied directories. The accuracy backbone of
     * both the build tasks and the dev watch sessions: after a full accounting of everything
     * that legitimately exists, whatever remains is stale and must go.
     */
    fun sweepStaleOutputs(
        outDir: File,
        ext: String,
        keepRelativePaths: Set<String>,
    ) {
        if (!outDir.isDirectory) return
        val keep = keepRelativePaths.map { it.replace('\\', '/') }.toSet()
        outDir
            .walkTopDown()
            .filter { it.isFile && it.extension == ext }
            .forEach { file ->
                val rel = file.relativeTo(outDir).path.replace('\\', '/')
                if (rel !in keep) {
                    if (file.delete()) {
                        logger.lifecycle("[ktox] pruned stale output: $rel")
                    } else {
                        logger.warn("[ktox] failed to prune stale output: $rel")
                    }
                }
            }
        outDir
            .walkBottomUp()
            .filter { it.isDirectory && it != outDir }
            .forEach { dir -> if (dir.listFiles()?.isEmpty() == true) dir.delete() }
    }

    /**
     * Copies the bundled runtime lib `[lib].[ext]` from the worker classloader into
     * [outDir].  When [overwrite] is `false` the copy is skipped if the file already
     * exists.  Resources are loaded from the worker classloader, which has every ktox
     * plugin JAR on its classpath; a missing resource is a silent no-op.
     */
    private fun copyRuntimeLib(
        lib: String,
        ext: String,
        outDir: File,
        overwrite: Boolean,
    ) {
        val libFile = File(outDir, "$lib.$ext")
        if (!overwrite && libFile.exists()) return
        KtoxTranspileRunner::class.java.classLoader
            .getResourceAsStream("$lib.$ext")
            ?.use { stream -> libFile.outputStream().use { stream.copyTo(it) } }
    }

    private data class FileSets(
        /** Files that the language-specific doTranspile callback should process. */
        val filesToProcess: Set<File>,
        /** Stale output files to delete (their Kotlin sources were removed). */
        val filesToRemove: Set<File>,
        /** Output-relative paths of files handled via explicit @KtoxLibrarySource. */
        val explicitLibraryPaths: List<String>,
    )

    /**
     * Inspects every parsed source file for `@KtoxLibrarySource` annotations and
     * partitions the source set accordingly.
     *
     * For each file that carries a `@KtoxLibrarySource` annotation matching the
     * current [languageType]:
     * - **Explicit source** (`source` is non-empty): the file is excluded from the
     *   transpile set; the specified source is copied to the output directory.
     * - **Auto-transpile** (`source` is blank): the file remains in the transpile
     *   set; the caller registers it in the library descriptor afterwards.
     *
     * Files that have `@KtoxLibrarySource` for a *different* language are excluded
     * from processing entirely (they have no output for the current language).
     */

    private fun prepareFileSets(
        params: Params,
        parsedFiles: Map<File, KtFile>,
        outDir: File,
        languageType: LanguageType,
    ): FileSets {
        // When treatAllAsLibrarySource is set, every file is a library source —
        // skip the annotation scan entirely and treat all files as normal transpile candidates.
        if (params.treatAllAsLibrarySource) {
            val filesToProcess: Set<File> =
                if (params.incremental) params.changedFiles else parsedFiles.keys.toSet()
            return FileSets(filesToProcess, params.removedFiles, emptyList())
        }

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
                val shouldCopy = !outFile.exists() || !params.incremental || file in params.changedFiles
                if (shouldCopy) {
                    val resolved =
                        KtoxLibrarySources.resolveSourceFile(
                            source = entry.second,
                            kotlinSourceFile = file,
                            classpath = params.classpath,
                            downloadCacheDir = params.temporaryDir,
                        )
                    if (resolved != null) {
                        outFile.parentFile?.mkdirs()
                        resolved.copyTo(outFile, overwrite = true)
                        logger.info(
                            "[ktox] Copied library source ${file.name} -> ${outFile.relativeTo(outDir)}",
                        )
                    } else {
                        logger.warn(
                            "[ktox] Could not resolve KtoxLibrarySource '${entry.second}' for ${file.name}",
                        )
                    }
                }
            }
            // source="" → auto-transpile; not in filesToSkip, falls through to doTranspile
        }

        val filesToProcess: Set<File> =
            if (params.incremental) {
                (params.changedFiles - filesToSkip)
            } else {
                (parsedFiles.keys - filesToSkip)
            }

        return FileSets(filesToProcess, params.removedFiles, explicitLibraryPaths)
    }

    /**
     * Copies library sources into [libResDir] and writes the library descriptor
     * and, when [fqnIndex] is non-empty, the FQN symbol-index descriptor.
     *
     * The library descriptor (`META-INF/ktox-<lang>-library.properties`) maps every
     * output-relative path to the classpath-resource path that a consuming
     * project can use to locate the bundled source file.  In the simple case
     * where the output path and resource path are identical (no renaming) each
     * line looks like: `subpkg/Foo.lua=subpkg/Foo.lua`.
     *
     * The symbol-index descriptor (`META-INF/ktox-<lang>-symbol-index.properties`)
     * maps declaration FQNs to the output-relative path (without extension) of the
     * file that contains that declaration.  Consuming projects merge this index into
     * their project-level symbol index so that library imports are resolved to the
     * correct require/include path even when the file name differs from the FQN.
     *
     * @param outDir             Root of the transpiled output tree (source of files
     *                           to copy into [libResDir]).
     * @param libraryOutputPaths Output-relative paths that should be included in
     *                           the descriptor.
     * @param languageType       Determines the descriptor file names.
     * @param libResDir          Destination directory; no-op if `null`.
     * @param fqnIndex           Map of declaration FQN → output-relative path without
     *                           extension.  Written to the symbol-index descriptor when
     *                           non-empty.  Defaults to empty (no symbol index written).
     */
    private fun generateLibraryResources(
        outDir: File,
        libraryOutputPaths: List<String>,
        languageType: LanguageType,
        libResDir: File?,
        fqnIndex: Map<String, String> = emptyMap(),
    ) {
        if (libResDir == null) return
        libResDir.mkdirs()

        val copiedPaths = mutableListOf<String>()
        for (outputPath in libraryOutputPaths) {
            val src = File(outDir, outputPath)
            if (!src.exists()) continue
            val dest = File(libResDir, outputPath)
            dest.parentFile?.mkdirs()
            src.copyTo(dest, overwrite = true)
            copiedPaths.add(outputPath)
        }

        // Only emit descriptor entries for files that were actually copied — if
        // transpilation failed for a source (e.g. caught exception, empty output),
        // the file won't exist in outDir and must not be listed in the descriptor,
        // otherwise consumers will silently fail to extract it from the JAR.
        val descriptorFile = File(libResDir, KtoxLibrarySources.descriptorResourcePath(languageType))
        descriptorFile.parentFile?.mkdirs()
        val sb = StringBuilder()
        sb.appendLine(
            "# ktox ${languageType.id} library sources — auto-generated by transpile${languageType.id.replaceFirstChar {
                it
                    .uppercaseChar()
            }}",
        )
        sb.appendLine("# Format: <output-relative-path>=<classpath-resource-path>")
        for (outputPath in copiedPaths.sorted()) {
            val normalised = outputPath.replace('\\', '/')
            sb.appendLine("$normalised=$normalised")
        }
        descriptorFile.writeText(sb.toString())
        logger.lifecycle(
            "[ktox] Generated ${languageType.id} library descriptor with ${copiedPaths.size} source(s)",
        )

        // Write the FQN symbol index when the library exposes indexed declarations.
        if (fqnIndex.isNotEmpty()) {
            val symbolIndexFile = File(libResDir, KtoxLibrarySources.symbolIndexResourcePath(languageType))
            symbolIndexFile.parentFile?.mkdirs()
            val indexSb = StringBuilder()
            indexSb.appendLine(
                "# ktox ${languageType.id} symbol index — auto-generated by transpile${languageType.id.replaceFirstChar {
                    it.uppercaseChar()
                }}",
            )
            indexSb.appendLine("# Format: <declaration-fqn>=<output-relative-path-without-extension>")
            for ((fqn, path) in fqnIndex.entries.sortedBy { it.key }) {
                val normalised = path.replace('\\', '/')
                indexSb.appendLine("$fqn=$normalised")
            }
            symbolIndexFile.writeText(indexSb.toString())
        }
    }

    /**
     * Builds a map of declaration FQN → output-relative path (without extension)
     * for all [parsedFiles] whose computed output path is listed in [allLibraryPaths].
     *
     * This map is written to the `META-INF/ktox-<lang>-symbol-index.properties`
     * descriptor so consuming projects can resolve library imports correctly even
     * when the Kotlin file name differs from the default FQN-derived path (e.g. a
     * top-level function `onGameEvent` declared in `OnGameEvent.kt`).
     */
    private fun buildLibraryFqnIndex(
        parsedFiles: Map<File, KtFile>,
        allLibraryPaths: List<String>,
        params: Params,
    ): Map<String, String> {
        val libraryPathSet = allLibraryPaths.toSet()
        val result = mutableMapOf<String, String>()
        for ((file, ktFile) in parsedFiles) {
            val outputPath = relativeOutputPath(file, params)
            if (outputPath !in libraryPathSet) continue
            val requirePath = outputPath.substringBeforeLast('.')
            val pkg = ktFile.packageFqName.asString()
            for (decl in ktFile.declarations) {
                val name = (decl as? KtNamedDeclaration)?.name ?: continue
                val fqn = if (pkg.isEmpty()) name else "$pkg.$name"
                result[fqn] = requirePath
            }
        }
        return result
    }

    /**
     * Resolves the output file path relative to the output directory for the
     * given [sourceFile], stripping [Params.rootNamespace] and replacing `.kt`.
     */
    fun relativeOutputPath(
        sourceFile: File,
        params: Params,
    ): String =
        KtoxTranspileTask
            .resolveRelativePath(sourceFile, params.sourceDirs, params.rootNamespace)
            .removeSuffix(".kt") + ".${params.outputFileExtension}"
}
