package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtFile

/**
 * The shared two-phase batch transpile: SERIAL lowering, PARALLEL emission.
 *
 * Constructing a file transpiler runs the PSI lowering, which MUTATES trees and resolves
 * ACROSS files — that never runs concurrently. Before it, every parsed declaration's K1
 * analysis is primed so the binding trace is READ-ONLY afterwards. Emission then only
 * reads (pristine-lowered trees, the primed trace, concurrent classpath caches), so files
 * emit independently on N workers, each with the transpiler classloader and the run's
 * symbol index pinned.
 *
 * Language entry points ([KotlinToLuaTranspiler.transpileBatchWithMapping] and the JS
 * equivalent) delegate here with their own `construct`/`emit` lambdas — the phase
 * structure, small-batch cutoff, and worker pooling exist exactly once.
 */
object KtoxBatch {
    /**
     * Batches at or under this size skip the whole-module K1 prime and run serially:
     * on-demand analysis of a few files costs far less than priming ~1000 declarations
     * (~16s on a real project). Incremental gradle runs pass only the CHANGED files, so
     * the everyday edit loop stays on this path.
     */
    const val SMALL_BATCH_SERIAL_LIMIT: Int = 8

    /**
     * Worker count for the parallel emission phase: `-Dktox.parallel=false` → 1
     * (fully serial, the debugging escape hatch), `-Dktox.parallel=N` → N, otherwise
     * `cores - 1` capped at 12 (emission is CPU-bound string building; the K1 oracle
     * behind it serializes on its own monitor anyway).
     */
    fun defaultTranspileParallelism(): Int {
        val prop = System.getProperty("ktox.parallel")
        return when {
            prop == "false" -> 1
            prop?.toIntOrNull() != null -> prop.toInt().coerceAtLeast(1)
            else -> (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 12)
        }
    }

    /**
     * Runs the two-phase batch over [files]. The caller must already hold the transpiler
     * classloader (language entry points wrap in [withTranspilerClassLoader]); workers
     * re-pin [classpathClassLoader] and the run's symbol index themselves.
     *
     * @param files (pre-parsed file, kotlin-relative path) pairs to transpile.
     * @param construct builds the language file transpiler — runs the lowering (SERIAL).
     * @param emit produces the file's output from the constructed transpiler (PARALLEL).
     * @return (kotlin-relative path, result) in the same order as [files].
     */
    fun <T> transpileBatch(
        files: List<Pair<KtFile, String>>,
        allParsedFiles: List<KtFile>,
        classpathClassLoader: ClassLoader,
        parallelism: Int = defaultTranspileParallelism(),
        construct: (ktFile: KtFile, relativePath: String) -> T,
        emit: (transpiler: T) -> TranspileResult,
    ): List<Pair<String, TranspileResult>> {
        // INCREMENTAL runs transpile a handful of changed files: the on-demand K1 path
        // analyzes only those files' declarations (~150ms/file) — pre-priming the WHOLE
        // module would dwarf the build. The full prime is only worth it when a large
        // batch amortizes it AND unlocks parallel emission (which NEEDS the read-only
        // trace). Small batches run serially on demand.
        val smallBatch = files.size <= SMALL_BATCH_SERIAL_LIMIT || parallelism <= 1

        // CROSS-TASK phase barrier: two tasks can share one warm parser's PSI
        // ([KtoxWarmPool] — the shared module's lua and js transpiles run concurrently
        // over the same trees). Lowering MUTATES trees and resolution reads across files,
        // so no task may emit (read) while another still lowers (writes). Per-project
        // write-for-lowering / read-for-emission. Single-task runs pay one uncontended
        // lock pair.
        val phaseLock =
            files.firstOrNull()?.first?.project?.let {
                phaseLocks.computeIfAbsent(it) { java.util.concurrent.locks.ReentrantReadWriteLock() }
            }

        phaseLock?.writeLock()?.lock()
        val lowered =
            try {
                if (!smallBatch) {
                    // Pre-resolve EVERY parsed declaration (resolution sources included) in ONE
                    // batched analyzer pass: emission queries types across files, and only a
                    // fully-primed trace is read-only. Data files (@file:KtoxDataFile) are in the
                    // module but body-excluded, so their declarations are skipped here. On a warm
                    // session this is a no-op (every declaration is already in the analyzed set).
                    val primeStarted = System.nanoTime()
                    KtoxAnalysis.primeAll(allParsedFiles)
                    KtoxTiming.log(primeStarted, "K1 prime (${allParsedFiles.size} files)")
                }

                // Phase 1 — SERIAL lowering (constructor side effect); already-LOWERED trees
                // (warm session) are skipped inside the constructor.
                val lowerStarted = System.nanoTime()
                val lowerCosts =
                    if (KtoxTiming.enabled) java.util.concurrent.ConcurrentHashMap<String, Long>() else null
                val built =
                    files.map { (ktFile, relativePath) ->
                        val t0 = System.nanoTime()
                        val fileTranspiler = construct(ktFile, relativePath)
                        lowerCosts?.put(relativePath, System.nanoTime() - t0)
                        relativePath to fileTranspiler
                    }
                KtoxTiming.log(lowerStarted, "lowering (${files.size} files, serial)")
                lowerCosts?.let { logSlowest("lowering", it) }
                built
            } finally {
                phaseLock?.writeLock()?.unlock()
            }

        phaseLock?.readLock()?.lock()
        try {

            // Phase 2 — emission: PARALLEL only for primed large batches (an unprimed trace
            // still takes K1 writes on demand, which is only safe single-threaded).
            val emitStarted = System.nanoTime()
            val emitCosts = if (KtoxTiming.enabled) java.util.concurrent.ConcurrentHashMap<String, Long>() else null
            val facts = EmissionFacts()
            val results =
                if (smallBatch) {
                    emissionFactsByThread.set(facts)
                    try {
                        lowered.map { (relativePath, fileTranspiler) ->
                            relativePath to transpileGuarded(relativePath) { emit(fileTranspiler) }
                        }
                    } finally {
                        emissionFactsByThread.set(null)
                    }
                } else {
                    // Same-content index for every file of this run — pin it on each worker.
                    val pinnedIndex = KtoxSymbolIndex.current()
                    val pool = java.util.concurrent.Executors.newFixedThreadPool(parallelism)
                    try {
                        // Submit LARGEST source first: the phase's wall clock is its tail, and a
                        // multi-thousand-line generated data file scheduled last runs alone at the
                        // end while every worker idles. (Results keep the caller's order below.)
                        val bySize =
                            files
                                .withIndex()
                                .sortedByDescending { (_, pair) -> pair.first.textLength }
                        val futuresByPath = HashMap<String, java.util.concurrent.Future<TranspileResult>>()
                        for ((index, _) in bySize) {
                            val (relativePath, fileTranspiler) = lowered[index]
                            futuresByPath[relativePath] =
                                pool.submit<TranspileResult> {
                                    withTranspilerClassLoader(classpathClassLoader) {
                                        pinnedIndex?.let { KtoxSymbolIndex.pinToThread(it) }
                                        emissionFactsByThread.set(facts)
                                        try {
                                            val t0 = System.nanoTime()
                                            transpileGuarded(relativePath) { emit(fileTranspiler) }
                                                .also { emitCosts?.put(relativePath, System.nanoTime() - t0) }
                                        } finally {
                                            emissionFactsByThread.set(null)
                                        }
                                    }
                                }
                        }
                        lowered.map { (relativePath, _) ->
                            relativePath to
                            try {
                                    futuresByPath.getValue(relativePath).get()
                                } catch (e: java.util.concurrent.ExecutionException) {
                                    throw e.cause ?: e
                                }
                        }
                    } finally {
                        pool.shutdown()
                    }
                }
            KtoxTiming.log(
                emitStarted,
                "emission (${files.size} files, ${if (smallBatch) "serial" else "$parallelism workers"})",
            )
            emitCosts?.let { logSlowest("emission", it) }
            return results
        } finally {
            phaseLock?.readLock()?.unlock()
        }
    }

    /**
     * Facts about a batch's whole compilation unit that every file's emission asks for, and that the frozen,
     * lowered trees answer the same for every file — a set of names over every file, say. Computed once per
     * batch and key, by whichever worker asks first, and live only through the EMISSION phase: the lowering
     * before it rewrites trees file by file, and a fact read mid-lowering is that moment's, not the batch's.
     * Unshared, every file's emission walked every file of the module for the enum names alone — a quarter of
     * pocket2's transpile CPU (JFR, 2026-10-03).
     */
    class EmissionFacts {
        private val facts = java.util.concurrent.ConcurrentHashMap<FactKey, Any>()

        @Suppress("UNCHECKED_CAST")
        fun <T : Any> of(
            name: String,
            owner: Any,
            compute: () -> T,
        ): T = facts.computeIfAbsent(FactKey(name, owner)) { compute() } as T
    }

    /** A fact's key: its name, and the IDENTITY of what it is about (a batch's file list). */
    private class FactKey(
        private val name: String,
        private val owner: Any,
    ) {
        override fun equals(other: Any?): Boolean = other is FactKey && other.name == name && other.owner === owner

        override fun hashCode(): Int = name.hashCode() * 31 + System.identityHashCode(owner)
    }

    private val emissionFactsByThread = ThreadLocal<EmissionFacts?>()

    /**
     * [compute]'s answer about [owner] under [name], shared by every file the batch on this thread emits —
     * or computed here and now, as it always was, outside a batch's emission phase.
     */
    fun <T : Any> sharedEmissionFact(
        name: String,
        owner: Any,
        compute: () -> T,
    ): T = emissionFactsByThread.get()?.of(name, owner, compute) ?: compute()

    /**
     * Per-PSI-project phase locks for warm-parser sharing (weak keys: a project dies with
     * its parser, and a retired parser's lock must not pin it).
     */
    private val phaseLocks =
        java.util.Collections.synchronizedMap(
            java.util.WeakHashMap<
                org.jetbrains.kotlin.com.intellij.openapi.project.Project,
                java.util.concurrent.locks.ReentrantReadWriteLock,
            >(),
        )

    /** Prints the three slowest files of a phase — a batch phase's wall clock is its TAIL. */
    private fun logSlowest(
        phase: String,
        costs: Map<String, Long>,
    ) {
        val slowest =
            costs.entries
                .sortedByDescending { it.value }
                .take(15)
                .joinToString(", ") { "${it.key}=${it.value / 1_000_000}ms" }
        if (slowest.isNotEmpty()) System.err.println("[ktox-timing] $phase slowest: $slowest")
    }

    /** Failing files MUST fail the build with the file named — a silently missing output
     * makes every class in it nil at runtime with no error pointing anywhere. */
    inline fun transpileGuarded(
        relativePath: String,
        block: () -> TranspileResult,
    ): TranspileResult =
        try {
            block()
        } catch (e: KtoxUnsupportedException) {
            throw e
        } catch (e: Exception) {
            // NEVER "Failed to transpile View.kt: null". A transpiler bug routinely throws a
            // message-less JDK exception (an empty-list `removeLast()` did, KTOX-ISSUES #220), and
            // a file name with no line, no expression and no cause left bisecting the file
            // statement by statement as the only way to find it. Name the exception and the frame
            // that threw when the exception itself says nothing.
            val detail =
                e.message?.takeIf { it.isNotBlank() }
                    ?: (
                        e::class.qualifiedName.orEmpty() +
                            e.stackTrace.firstOrNull { "com.isycat.ktox" in it.className }
                                ?.let { " at ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                                .orEmpty() +
                            " (no message — this is a ktox bug; please report the source it was transpiling)"
                    )
            throw RuntimeException("Failed to transpile $relativePath: $detail", e)
        }
}
