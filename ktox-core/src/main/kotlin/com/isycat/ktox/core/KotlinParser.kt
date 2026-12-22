package com.isycat.ktox.core

import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.cli.jvm.compiler.TopDownAnalyzerFacadeForJVM
import org.jetbrains.kotlin.cli.jvm.config.addJvmClasspathRoots
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.JVMConfigurationKeys
import org.jetbrains.kotlin.container.get
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.resolve.BindingContext
import java.io.File
import java.net.URLClassLoader

/**
 * Language-agnostic base class for tools that parse and analyse Kotlin source
 * files using the Kotlin PSI (Program Structure Interface).
 *
 * A single [KotlinCoreEnvironment] is created per instance and reused across
 * multiple calls to amortise the JVM warm-up cost.  Subclasses (e.g.
 * `KotlinToXTranspiler`) extend this class to add language-specific
 * transpilation or analysis logic on top of the shared parsing infrastructure.
 *
 * Instances must be [close]d when no longer needed to release the underlying
 * IntelliJ/PSI resources.
 *
 * Basic usage:
 * ```kotlin
 * KotlinParser().use { parser ->
 *     val pkg = parser.packageOf(sourceFile)
 *     val index = parser.buildSymbolIndex(allFiles, sourceDirs)
 * }
 * ```
 */
open class KotlinParser(
    classpath: Iterable<File> = emptyList(),
    /**
     * What this parser's target takes of the standard library written in Kotlin ([KtoxKotlinRuntime]): declared in the
     * files that name it before the frontend sees them. Nothing, unless a target says what.
     */
    val kotlinRuntime: KtoxKotlinRuntime = KtoxKotlinRuntime.NONE,
) : AutoCloseable {
    private val disposable = Disposer.newDisposable("KotlinParser")

    /**
     * The roots the frontend resolves classpath declarations against — the given [classpath], or
     * the process's own when none was given (tests, ad-hoc parsing), matching the JVM roots the
     * environment below is configured with.
     */
    private val resolutionRoots: List<File> =
        (
            classpath.toList().filter { it.exists() }.ifEmpty {
                System
                    .getProperty("java.class.path")
                    .split(File.pathSeparator)
                    .map(::File)
                    .filter { it.exists() }
            } + kotlinRuntime.libraryRoots
        ).distinct()

    val project get() = env.project

    /**
     * A [URLClassLoader] that includes the project's compile classpath so that
     * reflection-based `@NativeName` resolution (via [resolveNativeNameFromClasspath]
     * and related helpers) can load classes from external library dependencies.
     *
     * When no extra classpath is provided, this falls back to the parser's own
     * class loader (the Gradle plugin classloader).
     */
    val classpathClassLoader: ClassLoader =
        run {
            val files = classpath.filter { it.exists() }
            if (files.isEmpty()) {
                // The CALLER's context loader, not this class's defining loader: harnesses
                // (Gradle test workers) may load the consumer's classes in a CHILD of the
                // loader that holds ktox itself, and a parent cannot see downward — scans
                // and forName against the defining loader then resolve to NOTHING for
                // classes that are right there on the caller's classpath.
                Thread.currentThread().contextClassLoader ?: KotlinParser::class.java.classLoader
            } else {
                URLClassLoader(
                    files.map { it.toURI().toURL() }.toTypedArray(),
                    KotlinParser::class.java.classLoader,
                )
            }
        }

    // KotlinCoreEnvironment.createForProduction is K1 API; we suppress OPT_IN_USAGE because
    // PSI-based source parsing has no K2-native replacement yet.
    @Suppress("OPT_IN_USAGE")
    private val env: KotlinCoreEnvironment =
        KotlinCoreEnvironment.createForProduction(
            disposable,
            CompilerConfiguration().apply {
                put(CommonConfigurationKeys.MESSAGE_COLLECTOR_KEY, MessageCollector.NONE)
                put(CommonConfigurationKeys.MODULE_NAME, "ktox-module")
                // The K1 analysis (KtoxAnalysis oracle) resolves against real JVM roots: the
                // current JDK plus the compile classpath. With no explicit classpath (tests,
                // ad-hoc parsing) the process classpath stands in — same scope the reflective
                // classloader fallback above already uses.
                put(JVMConfigurationKeys.JDK_HOME, File(System.getProperty("java.home")))
                addJvmClasspathRoots(resolutionRoots)
            },
            EnvironmentConfigFiles.JVM_CONFIG_FILES,
        ).also {
            registerPsiMutationExtensionPoints()
            registerPomModel(it.project)
        }

    companion object {
        /**
         * Whether this JVM keeps one compiler environment alive for its whole life (`ktox.keepAnalysisEnvironment`, which
         * the test tasks set): a JVM that makes parser after parser - a test suite - otherwise loses the compiler's
         * application environment, and its index of every classpath jar, with each parser it closes, and the next one
         * builds both again. That was half of a small test's time.
         */
        private val KEEP_ENVIRONMENT: Boolean = System.getProperty("ktox.keepAnalysisEnvironment") == "true"

        @Volatile
        private var keepingEnvironment = false

        /** The parser that keeps the environment alive: never closed, and never asked anything. */
        private val keptEnvironment: KotlinParser by lazy {
            keepingEnvironment = true
            try {
                KotlinParser()
            } finally {
                keepingEnvironment = false
            }
        }

        /**
         * Line-ending + BOM normalization applied to every parsed source. The Kotlin PSI
         * lexer drops a declaration's leading annotations when the source uses Windows
         * `\r\n` endings (the `\r` detaches the annotation from the following declaration's
         * modifier list), silently breaking @NativeName resolution; a UTF-8 BOM attaches to
         * the `package` keyword and empties packageFqName (pocket2 #101). Line numbers are
         * preserved (same count of `\n`), so source maps are unaffected.
         */
        fun normalizeSource(text: String): String =
            text
                .removePrefix("﻿")
                .replace("\r\n", "\n")
                .replace("\r", "\n")

        /** FNV-1a hash of normalized source text — the [parsedSnapshot] content key. */
        fun sourceTextHash(normalizedText: String): Long {
            var h = -0x340d631b7bdddcdbL
            for (c in normalizedText) {
                h = h xor c.code.toLong()
                h *= 0x100000001b3L
            }
            return h
        }

        /** [sourceTextHash] of [file]'s current on-disk content, normalized like a parse. */
        fun sourceFileHash(file: File): Long = sourceTextHash(normalizeSource(file.readText()))

        /**
         * PSI MUTATION support: `PsiElement.replace()` (used by [KtoxLoweringPass] to rewrite the tree)
         * routes through ChangeUtil, which requires the `treeCopyHandler` application extension point —
         * the headless compiler environment doesn't register it (the IDE normally does). Registered once
         * per application container, guarded because multiple [KotlinParser] instances share it.
         */
        @Synchronized
        private fun registerPsiMutationExtensionPoints() {
            val area = org.jetbrains.kotlin.com.intellij.openapi.extensions.Extensions.getRootArea()
            val name = "org.jetbrains.kotlin.com.intellij.treeCopyHandler"
            if (!area.hasExtensionPoint(name)) {
                org.jetbrains.kotlin.com.intellij.core.CoreApplicationEnvironment
                    .registerApplicationExtensionPoint(
                        org.jetbrains.kotlin.com.intellij.openapi.extensions.ExtensionPointName
                            .create<org.jetbrains.kotlin.com.intellij.psi.impl.source.tree.TreeCopyHandler>(
                                name,
                            ),
                        org.jetbrains.kotlin.com.intellij.psi.impl.source.tree.TreeCopyHandler::class.java,
                    )
            }
            // ChangeUtil also consults the IndentHelper application service when splicing multi-line
            // replacements; the core environment ships none. Indentation of the REWRITTEN tree is
            // irrelevant (only emitted target code matters), so a zero-indent no-op suffices.
            val app =
                org.jetbrains.kotlin.com.intellij.openapi.application.ApplicationManager
                    .getApplication()
            val indentHelperClass =
                org.jetbrains.kotlin.com.intellij.psi.impl.source.codeStyle.IndentHelper::class.java
            if (app.getService(indentHelperClass) == null) {
                (app as org.jetbrains.kotlin.com.intellij.mock.MockApplication).registerService(
                    indentHelperClass,
                    object : org.jetbrains.kotlin.com.intellij.psi.impl.source.codeStyle.IndentHelper() {
                        override fun getIndent(
                            file: org.jetbrains.kotlin.com.intellij.psi.PsiFile,
                            element: org.jetbrains.kotlin.com.intellij.lang.ASTNode,
                        ): Int = 0

                        override fun getIndent(
                            file: org.jetbrains.kotlin.com.intellij.psi.PsiFile,
                            element: org.jetbrains.kotlin.com.intellij.lang.ASTNode,
                            includeNonSpace: Boolean,
                        ): Int = 0
                    },
                )
            }
        }

        /**
         * PSI mutation routes changes through the POM transaction machinery ([PomManager.getModel]);
         * the core environment ships no [PomModel] project service. A trivial run-the-transaction
         * implementation suffices for tree rewriting (the same approach ktlint uses for formatting).
         */
        private fun registerPomModel(project: org.jetbrains.kotlin.com.intellij.openapi.project.Project) {
            val pomModelClass = org.jetbrains.kotlin.com.intellij.pom.PomModel::class.java
            if (project.getService(pomModelClass) != null) return
            val pomModel =
                object :
                    org.jetbrains.kotlin.com.intellij.openapi.util.UserDataHolderBase(),
                    org.jetbrains.kotlin.com.intellij.pom.PomModel {
                    override fun runTransaction(
                        transaction: org.jetbrains.kotlin.com.intellij.pom.PomTransaction,
                    ) {
                        (transaction as org.jetbrains.kotlin.com.intellij.pom.impl.PomTransactionBase).run()
                    }

                    private val treeAspect = org.jetbrains.kotlin.com.intellij.pom.tree.TreeAspect()

                    @Suppress("UNCHECKED_CAST")
                    override fun <T : org.jetbrains.kotlin.com.intellij.pom.PomModelAspect> getModelAspect(
                        aspect: Class<T>,
                    ): T? =
                        if (aspect == org.jetbrains.kotlin.com.intellij.pom.tree.TreeAspect::class.java) {
                            treeAspect as T
                        } else {
                            null
                        }
                }
            (project as org.jetbrains.kotlin.com.intellij.mock.MockProject)
                .registerService(pomModelClass, pomModel)
        }
    }

    /** PSI factory shared by all parse calls on this instance. */
    val psiFactory: KtPsiFactory = KtPsiFactory(env.project, markGenerated = false)

    // ── K1 analysis (the KtoxAnalysis type oracle) ─────────────────────────────
    //
    // The latest parse of every file path this parser has seen. The analysis SESSION
    // (module container + lazy analyzer) is created over this snapshot on the oracle's
    // first query and invalidated ONLY by a new parse — never by lowering mutation, so
    // the recorded types stay keyed to PRISTINE node identities (mutated/synthesized
    // nodes simply miss and fall back to heuristics, by design).
    //
    // Bodies resolve PER TOP-LEVEL DECLARATION on demand: whole-module body resolve costs
    // milliseconds of tower call resolution per statement (tens of seconds on a real
    // project), while a build only needs the declarations it actually transpiles —
    // incremental builds analyze just the changed file's declarations.
    private val analysisFiles = LinkedHashMap<String, KtFile>()

    // Paths whose BODIES are never analyzed (@file:KtoxDataFile). Membership of the module is a
    // SEPARATE question from body resolution: a data file's DECLARATIONS (its classes and the
    // declared signatures of its top-level vals) are what every other file's inference keys on,
    // and dropping the file from the module made those declarations descriptor-less — every type
    // inferred from one collapsed to null, silently (#179). Guarded by the [analysisFiles] lock.
    private val bodyExcludedFiles = mutableSetOf<String>()

    @Volatile
    private var analysisDirty = true

    @Volatile
    private var analysisSession: AnalysisSession? = null

    private class AnalysisSession(
        val trace: org.jetbrains.kotlin.resolve.BindingTrace,
        val analyzer: org.jetbrains.kotlin.resolve.LazyTopDownAnalyzer,
        /** The frontend's analysis without its diagnostic checkers ([KtoxTopDownAnalyzer]); null runs the frontend's own. */
        val ktoxAnalyzer: KtoxTopDownAnalyzer?,
        private val declarationResolver: org.jetbrains.kotlin.resolve.lazy.LazyDeclarationResolver,
    ) {
        /** Resolves the signature of [declaration], a top-level declaration of a file this session holds, and no body. */
        fun describe(declaration: org.jetbrains.kotlin.psi.KtDeclaration) {
            org.jetbrains.kotlin.resolve.lazy.ForceResolveUtil.forceResolveAllContents(declarationResolver.resolveToDescriptor(declaration))
        }

        /** Resolves [declarations] - every one a top-level declaration of a file this session holds. */
        fun analyze(declarations: List<org.jetbrains.kotlin.psi.KtDeclaration>) {
            if (ktoxAnalyzer != null) {
                ktoxAnalyzer.analyzeDeclarations(declarations)
            } else {
                analyzer.analyzeDeclarations(org.jetbrains.kotlin.resolve.TopDownAnalysisMode.TopLevelDeclarations, declarations)
            }
        }

        // Concurrent (PsiElement equality IS identity): the oracle fast path reads this
        // set lock-free from every emission worker while the serial phases write it.
        val analyzedDeclarations: MutableSet<org.jetbrains.kotlin.psi.KtDeclaration> =
            java.util.concurrent.ConcurrentHashMap.newKeySet()
    }

    /**
     * [org.jetbrains.kotlin.cli.jvm.compiler.CliBindingTrace] with (a) the NoScopeRecord
     * slice filter (lexical-scope records are IDE-only bloat the CLI trace skips) and
     * (b) READ-WRITE-locked access, so the parallel EMISSION workers' type queries never
     * serialize against each other.
     *
     * The locking makes every individual record atomic. It does NOT make concurrent
     * `analyzeDeclarations` safe, and the two were confused for a long time: two workers can
     * both RESOLVE the same shared descriptor and both try to record it, and a write-once slice
     * rejects the second whatever lock is held. That is why [primeAllDeclarations] is serial —
     * see the note there.
     */
    private class KtoxSynchronizedBindingTrace(
        project: org.jetbrains.kotlin.com.intellij.openapi.project.Project,
    ) : org.jetbrains.kotlin.cli.jvm.compiler.CliBindingTrace(project) {
        // READ-WRITE lock, not a monitor: after the batch prime the trace is read-only,
        // and the parallel emission workers issue hundreds of thousands of type queries —
        // exclusive locking on reads serialized the whole emission phase. The underlying
        // SlicedMap does plain map reads (no mutate-on-read), so concurrent readers under
        // the read lock are safe; writes (resolution recording) stay exclusive.
        private val lock = java.util.concurrent.locks.ReentrantReadWriteLock()

        private inline fun <T> read(block: () -> T): T {
            lock.readLock().lock()
            try {
                return block()
            } finally {
                lock.readLock().unlock()
            }
        }

        private inline fun <T> write(block: () -> T): T {
            lock.writeLock().lock()
            try {
                return block()
            } finally {
                lock.writeLock().unlock()
            }
        }

        override fun <K, V> record(
            slice: org.jetbrains.kotlin.util.slicedMap.WritableSlice<K, V>,
            key: K,
            value: V,
        ) {
            if (slice === org.jetbrains.kotlin.resolve.BindingContext.LEXICAL_SCOPE ||
                slice === org.jetbrains.kotlin.resolve.BindingContext.DATA_FLOW_INFO_BEFORE
            ) {
                return
            }
            write { super.record(slice, key, value) }
        }

        override fun <K> record(
            slice: org.jetbrains.kotlin.util.slicedMap.WritableSlice<K, Boolean>,
            key: K,
        ) {
            write { super.record(slice, key) }
        }

        override fun <K, V> get(
            slice: org.jetbrains.kotlin.util.slicedMap.ReadOnlySlice<K, V>,
            key: K,
        ): V? =
            // CliBindingTrace.get LAZILY RESOLVES the descriptor (i.e. WRITES) on a null
            // hit of the declaration-descriptor slices — those must hold the write lock
            // (reentrant with record); a read lock could never upgrade. The hot emission
            // queries (expression types) stay on the shared read path.
            if (slice === org.jetbrains.kotlin.resolve.BindingContext.CLASS ||
                slice === org.jetbrains.kotlin.resolve.BindingContext.FUNCTION ||
                slice === org.jetbrains.kotlin.resolve.BindingContext.CONSTRUCTOR ||
                slice === org.jetbrains.kotlin.resolve.BindingContext.VARIABLE
            ) {
                write { super.get(slice, key) }
            } else {
                read { super.get(slice, key) }
            }

        override fun <K, V> getKeys(
            slice: org.jetbrains.kotlin.util.slicedMap.WritableSlice<K, V>,
        ): Collection<K> = read { super.getKeys(slice) }

        override fun getType(expression: org.jetbrains.kotlin.psi.KtExpression): org.jetbrains.kotlin.types.KotlinType? =
            read { super.getType(expression) }

        override fun recordType(
            expression: org.jetbrains.kotlin.psi.KtExpression,
            type: org.jetbrains.kotlin.types.KotlinType?,
        ) {
            write { super.recordType(expression, type) }
        }

        override fun report(diagnostic: org.jetbrains.kotlin.diagnostics.Diagnostic) {
            write { super.report(diagnostic) }
        }
    }

    // The registry holds providers WEAKLY (a strong one would pin the project key via this
    // parser); this field is the strong reference keeping the wiring alive for our lifetime.
    private val analysisProvider: (org.jetbrains.kotlin.psi.KtElement) -> BindingContext? =
        { element -> bindingContextFor(element) }

    // Same strong-reference pattern for the batch-prime face (KtoxAnalysis.primeAll).
    private val batchPrimer: (Collection<KtFile>) -> Unit = { files -> primeAllDeclarations(files) }

    // And for the signatures alone (KtoxAnalysis.describe).
    private val describer: (org.jetbrains.kotlin.psi.KtDeclaration) -> Unit = { declaration ->
        synchronized(this) { ensureAnalysisSession()?.describe(declaration) }
    }

    init {
        if (KEEP_ENVIRONMENT && !keepingEnvironment) keptEnvironment
        KtoxAnalysis.registerProvider(env.project, analysisProvider)
        KtoxAnalysis.registerBatchPrimer(env.project, batchPrimer)
        KtoxAnalysis.registerDescriber(env.project, describer)
        // What the libraries on this classpath EMITTED, from the records their archives carry —
        // the one fact that tells a jar class ktox transpiled from one that only types a foreign
        // object. See [KtoxAnalysis.registerEmittedDeclarations].
        KtoxAnalysis.registerEmittedDeclarations(
            env.project,
            KtoxLibrarySources.readEmittedDeclarations(resolutionRoots),
        )
    }

    /**
     * The K1 [BindingContext] with [element]'s containing top-level declaration resolved,
     * or null when analysis is unavailable (the oracle then degrades to heuristic
     * resolution). Declaration bodies are analyzed on first demand and cached.
     *
     * The ALREADY-ANALYZED path takes no lock: after a batch prime, every one of the
     * (hundreds of thousands of) oracle queries from the parallel emission workers used
     * to serialize on this parser's monitor — the reason emission barely scaled.
     */
    fun bindingContextFor(element: org.jetbrains.kotlin.psi.KtElement): BindingContext? {
        if (!analysisDirty) {
            analysisSession?.let { session ->
                val topLevel = topLevelDeclarationOf(element) ?: return session.trace.bindingContext
                if (topLevel in session.analyzedDeclarations) return session.trace.bindingContext
            }
        }
        return bindingContextForSlow(element)
    }

    /**
     * The top-level declaration holding [element] — the one declaration on its parent chain whose parent is
     * the file — or null outside any. A plain walk: every oracle query asks this of its element, millions of
     * times a module, and a sequence with its filter and iterator allocated three objects a query for it.
     */
    private fun topLevelDeclarationOf(
        element: org.jetbrains.kotlin.psi.KtElement,
    ): org.jetbrains.kotlin.psi.KtDeclaration? {
        // By AST parents: the node whose parent is the file's is the one, and only its PSI is asked for. A stub-based
        // element's getParent() makes stub checks on the way (a thread-local read each).
        var node: org.jetbrains.kotlin.com.intellij.lang.ASTNode? = element.node
        while (node != null) {
            val parent = node.treeParent ?: return null
            if (parent is org.jetbrains.kotlin.com.intellij.psi.impl.source.tree.FileElement) {
                return node.psi as? org.jetbrains.kotlin.psi.KtDeclaration
            }
            node = parent
        }
        return null
    }

    @Synchronized
    private fun bindingContextForSlow(element: org.jetbrains.kotlin.psi.KtElement): BindingContext? =
        KtoxTiming.count("K1 bindingContextFor") { bindingContextForUncounted(element) }

    private fun bindingContextForUncounted(element: org.jetbrains.kotlin.psi.KtElement): BindingContext? {
        val session = ensureAnalysisSession() ?: return null
        val topLevel =
            topLevelDeclarationOf(element)
                ?: return session.trace.bindingContext
        // A declaration the LOWERING synthesized has no descriptor — analysis ran before the
        // mutation — so analyzing it can only fail. The existing trace is the right answer: the
        // synthesized subtree's own nodes answer null types, which is the oracle's contract for
        // lowering-synthesized PSI.
        if (topLevel.getUserData(KtoxLoweringPass.SYNTHESIZED_DECLARATION) == true) {
            return session.trace.bindingContext
        }
        // A BODY-EXCLUDED declaration (@file:KtoxDataFile) is never body-resolved: that resolution
        // is the whole cost (#45) and buys nothing for a data table. Its declaration SIGNATURES
        // still resolve — the file is in the module — so references from other files keep types.
        val bodyExcluded =
            synchronized(analysisFiles) { topLevel.containingKtFile.name in bodyExcludedFiles }
        if (bodyExcluded) return session.trace.bindingContext
        if (session.analyzedDeclarations.add(topLevel)) {
            val started = System.nanoTime()
            try {
                session.analyze(listOf(topLevel))
            } catch (e: Throwable) {
                // The declaration stays marked: a failing declaration would otherwise
                // re-analyze (and re-fail) on every query against it.
                reportAnalysisFailure((topLevel as? KtNamedDeclaration)?.name, e)
            }
            KtoxTiming.add("K1 analyzeDeclaration", System.nanoTime() - started)
        }
        return session.trace.bindingContext
    }

    /**
     * Analyze EVERY not-yet-analyzed top-level declaration of [files] in ONE analyzer pass.
     * The per-declaration on-demand path ([bindingContextFor]) pays the full
     * LazyTopDownAnalyzer machinery per call — ~12ms of overhead per declaration on a real
     * project, dwarfing the actual body resolution. Batch pre-priming turns 1000+ tiny
     * analyzer invocations into one. Body-excluded files (@file:KtoxDataFile) are skipped;
     * a failing batch degrades to the per-declaration path so one broken declaration doesn't
     * lose the rest.
     */
    @Synchronized
    fun primeAllDeclarations(files: Collection<KtFile>) {
        val session = ensureAnalysisSession() ?: return
        val declarations =
            files
                .filter { file ->
                    synchronized(analysisFiles) {
                        analysisFiles.containsKey(file.name) && file.name !in bodyExcludedFiles
                    }
                }
                .flatMap { it.declarations }
                .filter { session.analyzedDeclarations.add(it) }
        // A body-excluded file's declarations are as analyzed as they will ever be — the trace answers them
        // without analysis ([bindingContextForUncounted]) — and marked so, the lock-free path answers them too.
        // Unmarked, every query from a data file (the largest files, millions of queries) took the locked walk
        // to the same answer.
        for (file in files) {
            val excluded = synchronized(analysisFiles) { analysisFiles.containsKey(file.name) && file.name in bodyExcludedFiles }
            if (excluded) session.analyzedDeclarations.addAll(file.declarations)
        }
        if (declarations.isEmpty()) return
        val started = System.nanoTime()
        // SERIAL by default. Fanning the batch across a pool looked safe — the trace is
        // synchronized, so no write is lost — but atomic writes are not the property that matters:
        // two workers RESOLVE the same shared descriptor and both record it, and K1's write-once
        // slices reject the second. On pocket2 that threw `Rewrite at slice
        // CONSTRUCTOR_RESOLVED_DELEGATION_CALL` for every exception subclass sharing a supertype
        // constructor, and each throw dropped a whole chunk of declarations to heuristic typing —
        // a DIFFERENT set every build. Measured: 27 poisoned declarations parallel, 0 serial.
        // Batches cannot be partitioned to avoid this: resolving a subclass forces its supertype's
        // delegation call, so any two batches can collide through a shared base.
        //
        // `-Dktox.parallelAnalysis=true` (or `=N` workers) opts back into the fast, UNSOUND path;
        // it bought ~17% of transpile wall-clock on pocket2, at the cost of silently wrong types.
        val parallelProp = System.getProperty("ktox.parallelAnalysis")
        val workers =
            when {
                parallelProp == null || parallelProp == "false" -> 1
                parallelProp.toIntOrNull() != null -> parallelProp.toInt().coerceAtLeast(1)
                else -> (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 6)
            }
        if (workers > 1) {
            System.err.println(
                "[ktox] Warning: ktox.parallelAnalysis is set — concurrent K1 analysis can drop a " +
                    "declaration's types to heuristics nondeterministically. Unset it if emission looks wrong.",
            )
        }
        fun analyze(batch: List<org.jetbrains.kotlin.psi.KtDeclaration>) {
            try {
                session.analyze(batch)
            } catch (e: Throwable) {
                // NO RETRY. A batch that throws part-way has already recorded the declarations it
                // got through, and re-analysing those re-records write-once slices — the retry was
                // itself a `Rewrite at slice` generator, turning one genuine failure into a whole
                // chunk of heuristically-typed declarations.
                reportAnalysisFailure(
                    batch.mapNotNull { (it as? KtNamedDeclaration)?.name }.joinToString(", ").ifEmpty { "?" },
                    e,
                )
            }
        }
        if (workers <= 1 || declarations.size < 8) {
            analyze(declarations)
        } else {
            // SMALL chunks, MANY tasks: declaration bodies vary wildly in size, so
            // one-big-chunk-per-worker left the pool idling behind the heaviest chunk
            // (the pool's shared queue is the load balancer).
            val chunkSize = (declarations.size / (workers * 4)).coerceIn(1, 16)
            val pool = java.util.concurrent.Executors.newFixedThreadPool(workers)
            try {
                declarations
                    .chunked(chunkSize)
                    .map { chunk -> pool.submit { analyze(chunk) } }
                    .forEach { it.get() }
            } finally {
                pool.shutdown()
            }
        }
        KtoxTiming.add("K1 analyzeDeclaration", System.nanoTime() - started)
    }

    /**
     * A top-level declaration whose K1 analysis failed has NO recorded types, and every consumer
     * that asks about anything inside it gets null and quietly picks its other branch — `x.size`
     * instead of `#x`, a member read instead of a length, an extension instead of a member. Those
     * are different MEANINGS, not degraded ones, and the wrong one loads fine and dies at runtime.
     *
     * So this fails the build by default. The old stderr warning scrolled past in every build while
     * the emission it invalidated shipped. `-Dktox.analysisFailureIsFatal=false` restores the warning
     * for anyone who hits a K1 corner and needs to get a build out — it is a known-unsound build.
     */
    private fun reportAnalysisFailure(
        declarations: String?,
        cause: Throwable,
    ) {
        val message =
            "ktox: K1 analysis of '${declarations ?: "?"}' failed (${cause.message}). Types inside it " +
                "cannot be resolved, and every emission decision that asks for one would silently take " +
                "its fallback branch — a different meaning, not a rougher one. Fix the declaration, or " +
                "set -Dktox.analysisFailureIsFatal=false to build anyway with heuristic types."
        if (System.getProperty("ktox.analysisFailureIsFatal") == "false") {
            System.err.println("[ktox] Warning: $message")
            return
        }
        throw KtoxUnsupportedException(message)
    }

    @Synchronized
    private fun ensureAnalysisSession(): AnalysisSession? {
        if (analysisDirty) {
            analysisDirty = false
            val started = System.nanoTime()
            analysisSession =
                try {
                    val files = synchronized(analysisFiles) { analysisFiles.values.toList() }
                    // The runtime's Kotlin is the program's from here on: the frontend is about to read the files.
                    kotlinRuntime.declareIn(files, psiFactory)
                    if (files.isEmpty()) {
                        null
                    } else {
                        val trace = KtoxSynchronizedBindingTrace(env.project)
                        val container =
                            TopDownAnalyzerFacadeForJVM.createContainer(
                                env.project,
                                files,
                                trace,
                                env.configuration,
                                env::createPackagePartProvider,
                                { storageManager, ktFiles ->
                                    org.jetbrains.kotlin.resolve.lazy.declarations
                                        .FileBasedDeclarationProviderFactory(storageManager, ktFiles)
                                },
                            )
                        // The checkers only report; a transpiler reads the trace. `-Dktox.k1.checkers=true` keeps them, for
                        // comparison.
                        val checkers = System.getProperty("ktox.k1.checkers") == "true"
                        AnalysisSession(
                            trace,
                            container.create(org.jetbrains.kotlin.resolve.LazyTopDownAnalyzer::class.java),
                            if (checkers) null else KtoxTopDownAnalyzer(container, trace),
                            container.get<org.jetbrains.kotlin.resolve.lazy.LazyDeclarationResolver>(),
                        )
                    }
                } catch (e: Throwable) {
                    System.err.println(
                        "[ktox] Warning: K1 analysis unavailable (${e.message}); " +
                            "type resolution falls back to heuristics",
                    )
                    null
                }
            KtoxTiming.log(started, "K1 analysis session (${analysisFiles.size} files)")
        }
        return analysisSession
    }

    /**
     * Parse [sourceFile] and return its PSI representation as a [KtFile].
     *
     * The file is read from disk on each call.  Callers that need to parse
     * the same file multiple times should cache the result themselves.
     */
    fun parseFile(sourceFile: File): KtFile {
        val text = normalizeSource(sourceFile.readText())
        val hash = sourceTextHash(text)
        val path = sourceFile.absolutePath
        // Content-hash memo: an UNCHANGED file returns its existing KtFile — stable PSI
        // identity is what lets a warm parser ([KtoxWarmPool]) share a completed analysis
        // session across task runs (a re-parse would orphan the whole binding trace), and
        // it stops a same-content re-parse from gratuitously invalidating the session.
        // `compute` gives per-path exclusive parsing, so two tasks sharing this parser can
        // never race the same file into two PSI trees.
        val entry =
            parseMemo.compute(path) { _, old ->
                if (old != null && old.contentHash == hash) old else ParsedSource(hash, createAndRegister(path, text))
            }
        return entry!!.ktFile
    }

    private fun createAndRegister(
        path: String,
        normalizedText: String,
    ): KtFile =
        psiFactory
            .createFile(path, kotlinRuntime.importLibraryInto(normalizedText, psiFactory))
            .also { ktFile ->
                // @file:KtoxDataFile marks declarative data whose BODIES are never analyzed (full
                // analysis pays tower call resolution PER STATEMENT; a generated 10k-line data
                // table costs tens of seconds for zero resolution value). The file still JOINS the
                // module: K1 resolves declaration signatures lazily and only for what is actually
                // referenced, so a class declared beside the table (`class AITeamConfig(...)`) keeps
                // a descriptor and every chain seeded by it keeps a type. Removing the file instead
                // made those references resolve to NOTHING, and each collapsed type silently
                // degraded to a fabricated receiver name (#179).
                val isDataFile =
                    ktFile.fileAnnotationList
                        ?.annotationEntries
                        ?.any { it.shortName?.asString() == "KtoxDataFile" } == true
                synchronized(analysisFiles) {
                    analysisFiles[path] = ktFile
                    analysisDirty = true
                    if (isDataFile) bodyExcludedFiles.add(path) else bodyExcludedFiles.remove(path)
                }
            }

    private class ParsedSource(
        val contentHash: Long,
        val ktFile: KtFile,
    )

    private val parseMemo = java.util.concurrent.ConcurrentHashMap<String, ParsedSource>()

    /** (absolute path → normalized-content hash) of every file this parser has parsed. */
    fun parsedSnapshot(): Map<String, Long> = parseMemo.mapValues { it.value.contentHash }

    /** (absolute path → latest parse) of every file this parser has parsed. */
    fun parsedFiles(): Map<String, KtFile> = parseMemo.mapValues { it.value.ktFile }

    /**
     * Re-parses every memoized file whose tree the lowering has MUTATED (it carries the
     * `LOWERED` mark), or that was given the runtime functions it called
     * ([KtoxKotlinRuntime.hasChosenFor]), from its current on-disk content, so the parser holds only PRISTINE
     * trees again — the one state the K1 analysis session may be built over (see the
     * class-level note: a mixed world of lowered and pristine trees can never be re-analyzed
     * safely). A file that no longer exists on disk is forgotten instead.
     *
     * A long-lived parser (a `dev` watch session) calls this before every batch: the previous
     * batch lowered the trees it emitted in place, exactly as a build does, and the next batch
     * must see the same world a fresh parser would — every unchanged file pristine, the K1
     * module over pristine declarations. Returns the number of files re-parsed.
     */
    fun restorePristine(): Int {
        var restored = 0
        for ((path, entry) in parseMemo.entries.toList()) {
            if (entry.ktFile.getUserData(KtoxLoweringPass.LOWERED) != true && !KtoxKotlinRuntime.hasChosenFor(entry.ktFile)) continue
            val file = File(path)
            if (!file.isFile) {
                forgetFile(file)
                continue
            }
            val text = normalizeSource(file.readText())
            parseMemo[path] = ParsedSource(sourceTextHash(text), createAndRegister(path, text))
            restored++
        }
        return restored
    }

    /**
     * Drops [sourceFile] from the parse memo AND the K1 module: a deleted source must stop
     * contributing declarations, as it would in a fresh parser that never saw it.
     */
    fun forgetFile(sourceFile: File) {
        val path = sourceFile.absolutePath
        parseMemo.remove(path)
        synchronized(analysisFiles) {
            if (analysisFiles.remove(path) != null) analysisDirty = true
            bodyExcludedFiles.remove(path)
        }
    }

    /**
     * Return the Kotlin package name declared at the top of [sourceFile],
     * or an empty string if there is none.
     */
    fun packageOf(sourceFile: File): String = parseFile(sourceFile).packageFqName.asString()

    /**
     * Build a symbol index mapping every top-level Kotlin declaration FQN to
     * the require path of the source file that will contain it after transpilation.
     *
     * The index enables transpilers to correctly resolve imports of top-level
     * *functions* and *properties* (whose last FQN segment is lower-camel and
     * therefore does not match a file name) to the actual file that defines them,
     * and to deduplicate require calls when multiple symbols come from the same file.
     *
     * @param sourceFiles all Kotlin source files in the project.
     * @param sourceDirs  all source-set root directories used to compute the
     *   relative path of each file.
     * @param rootNamespace package prefix to strip from paths (e.g.
     *   `"com.example"`).  Pass an empty string for no stripping.
     */
    fun buildSymbolIndex(
        sourceFiles: Iterable<File>,
        sourceDirs: Iterable<File>,
        rootNamespace: String = "",
    ): Map<String, String> {
        val index = mutableMapOf<String, String>()
        val rootPrefix =
            if (rootNamespace.isNotEmpty()) {
                rootNamespace.replace('.', '/') + "/"
            } else {
                ""
            }
        for (file in sourceFiles) {
            try {
                val ktFile = parseFile(file)
                val pkg = ktFile.packageFqName.asString()
                val requirePath =
                    run {
                        val srcDir = sourceDirs.firstOrNull { file.startsWith(it) }
                        val rel =
                            if (srcDir != null) {
                                file.relativeTo(srcDir).invariantSeparatorsPath
                            } else {
                                file.name
                            }
                        val stripped =
                            if (rootPrefix.isNotEmpty() && rel.startsWith(rootPrefix)) {
                                rel.removePrefix(rootPrefix)
                            } else {
                                rel
                            }
                        stripped.removeSuffix(".kt")
                    }
                for (decl in ktFile.declarations) {
                    val name = (decl as? KtNamedDeclaration)?.name ?: continue
                    val fqn = if (pkg.isEmpty()) name else "$pkg.$name"
                    index[fqn] = requirePath
                }
            } catch (e: Exception) {
                System.err.println("[ktox] Warning: failed to index ${file.name}: ${e.message}")
            }
        }
        return index
    }

    /**
     * Like [buildSymbolIndex] but uses pre-parsed [KtFile] instances instead of reading
     * from disk.  Pass this a snapshot of your file-to-KtFile cache; entries are never
     * re-read from disk, which makes the call effectively zero-I/O.
     *
     * @param parsedFiles pairs of (source [File], already-parsed [KtFile]).  The [File]
     *   is used purely for path computation; it does not need to exist on disk.
     * @param sourceDirs  source-set root directories used to compute relative paths.
     * @param rootNamespace package prefix to strip (empty = no stripping).
     */
    fun buildSymbolIndexFromParsed(
        parsedFiles: Iterable<Pair<File, KtFile>>,
        sourceDirs: Iterable<File>,
        rootNamespace: String = "",
    ): Map<String, String> {
        val index = mutableMapOf<String, String>()
        val rootPrefix =
            if (rootNamespace.isNotEmpty()) {
                rootNamespace.replace('.', '/') + "/"
            } else {
                ""
            }
        for ((file, ktFile) in parsedFiles) {
            try {
                val pkg = ktFile.packageFqName.asString()
                val requirePath =
                    run {
                        val srcDir = sourceDirs.firstOrNull { file.startsWith(it) }
                        val rel =
                            if (srcDir != null) {
                                file.relativeTo(srcDir).invariantSeparatorsPath
                            } else {
                                file.name
                            }
                        val stripped =
                            if (rootPrefix.isNotEmpty() && rel.startsWith(rootPrefix)) {
                                rel.removePrefix(rootPrefix)
                            } else {
                                rel
                            }
                        stripped.removeSuffix(".kt")
                    }
                for (decl in ktFile.declarations) {
                    val name = (decl as? KtNamedDeclaration)?.name ?: continue
                    val fqn = if (pkg.isEmpty()) name else "$pkg.$name"
                    index[fqn] = requirePath
                }
            } catch (e: Exception) {
                System.err.println("[ktox] Warning: failed to index ${file.name}: ${e.message}")
            }
        }
        return index
    }

    override fun close() {
        KtoxAnalysis.unregisterProvider(env.project)
        analysisSession = null
        synchronized(analysisFiles) {
            analysisFiles.clear()
            bodyExcludedFiles.clear()
        }
        (classpathClassLoader as? URLClassLoader)?.close()
        Disposer.dispose(disposable)
    }
}
