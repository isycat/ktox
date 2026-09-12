package com.isycat.ktox.core

import java.io.File

/**
 * The daemon-resident WARM SESSION pool (#44): [KotlinParser] instances — with their
 * parsed PSI, lowered trees, and completed K1 analysis sessions — outlive a single task
 * run and are reused by later runs in the same worker classloader.
 *
 * ## What makes reuse legal
 * A parser is reused ONLY when every source file it has ever parsed still has byte-equal
 * (normalized) content on disk, and no parsed file has disappeared from the requested
 * set. Any drift retires the WHOLE parser and a fresh one is built: the K1 binding trace
 * is keyed by PSI node identity and analysis must only ever see PRISTINE trees, so a
 * mixed world (some files re-parsed pristine, some still lowered from the previous run)
 * can never be re-analyzed safely. All-or-nothing is the entire correctness argument.
 *
 * Files the parser has NOT yet seen are compatible (they parse on demand into the same
 * session) — that is what lets two CONCURRENT tasks over the same sources (the shared
 * module's lua and js transpiles) share one parser from the first build.
 *
 * ## What this buys
 * - A repeat run over unchanged sources skips parsing, the K1 prime, and (via the
 *   `LOWERED` skip in [KtFileTranspiler]) the whole lowering pass — emission only.
 * - The shared module's second-language transpile rides the first one's session.
 * - Stateless language transpilers (they never parse; they carry the environment and the
 *   classpath loader) are pooled by configuration alone.
 *
 * Retired/evicted parsers are closed once their last user releases them. Pool size is
 * bounded ([MAX_ENTRIES], LRU).
 *
 * ## Why this is OPT-IN (`-Dktox.warmSession=true`)
 * Under Gradle 9's `classLoaderIsolation`, EVERY work action gets a fresh isolated
 * classloader (verified empirically: four distinct loader identities across the four
 * transpile tasks of one build, and new ones every build) — statics never survive between
 * tasks, so this pool can never hit there and its jar-copy machinery would be pure
 * overhead. The pool becomes effective wherever the hosting classloader IS persistent:
 * process-isolated worker daemons (Gradle reuses those across builds), embedders, watch
 * sessions, and tests. Default OFF keeps the Gradle path zero-cost; the correctness
 * machinery it depends on (content-memoized [KotlinParser.parseFile], the `LOWERED`
 * skip, [KtoxBatch]'s phase lock) is unconditional and shared.
 */
object KtoxWarmPool {
    val enabled: Boolean get() = System.getProperty("ktox.warmSession") == "true"

    private const val MAX_ENTRIES = 6

    private class Entry(
        val key: String,
        val parser: KotlinParser,
        var refs: Int = 0,
        var retired: Boolean = false,
        var lastUse: Long = System.nanoTime(),
    )

    private val entries = LinkedHashMap<String, Entry>()
    private val byParser = java.util.IdentityHashMap<KotlinParser, Entry>()

    /**
     * A pooled parser for [key], validated against [sourceFiles]' current content, or a
     * fresh one from [create]. ALWAYS pair with [release] (try/finally).
     *
     * @param sourceFiles the source set the caller is about to parse — an empty list means
     *   the instance never parses (a stateless language transpiler) and is always reusable.
     */
    fun <T : KotlinParser> acquire(
        key: String,
        sourceFiles: Collection<File>,
        create: () -> T,
    ): T {
        if (!enabled) return create()
        log("loader=${System.identityHashCode(KtoxWarmPool::class.java.classLoader)}")
        synchronized(this) {
            val existing = entries[key]
            if (existing != null && !existing.retired) {
                if (snapshotCompatible(existing.parser, sourceFiles)) {
                    existing.refs++
                    existing.lastUse = System.nanoTime()
                    log("HIT ${key.take(60)}…")
                    @Suppress("UNCHECKED_CAST")
                    return existing.parser as T
                }
                // Source drift: retire in place (closed when the last user releases).
                log("RETIRE (source drift) ${key.take(60)}…")
                existing.retired = true
                entries.remove(key)
                if (existing.refs == 0) closeQuietly(existing)
            } else if (existing == null) {
                log("MISS (no entry among ${entries.size}) ${key.take(60)}…")
            }
        }
        // Create OUTSIDE the pool lock (environment setup takes ~0.5s).
        val created = create()
        synchronized(this) {
            val entry = Entry(key, created, refs = 1)
            entries[key]?.let { racer ->
                // Another thread registered the same key while we were creating.
                if (!racer.retired && snapshotCompatible(racer.parser, sourceFiles)) {
                    // Share ITS instance; ours never parsed — safe to close once.
                    racer.refs++
                    racer.lastUse = System.nanoTime()
                    runCatching { created.close() }
                    @Suppress("UNCHECKED_CAST")
                    return racer.parser as T
                }
                // Incompatible racer: retire it so its eventual release closes it.
                racer.retired = true
                if (racer.refs == 0) closeQuietly(racer)
            }
            entries[key] = entry
            byParser[created] = entry
            evictOverflow()
        }
        return created
    }

    /** Returns a pooled instance to the pool; closes it if it was retired or unpooled. */
    fun release(parser: KotlinParser) {
        if (!enabled) {
            parser.close()
            return
        }
        val toClose: Entry?
        synchronized(this) {
            val entry = byParser[parser]
            if (entry == null) {
                // Acquired while pooling was on but never registered (lost the create race
                // and was closed there) — or foreign. Nothing to do; never double-close.
                return
            }
            entry.refs = (entry.refs - 1).coerceAtLeast(0)
            entry.lastUse = System.nanoTime()
            toClose = if (entry.retired && entry.refs == 0) entry else null
        }
        toClose?.let { closeQuietly(it) }
    }

    /**
     * True when [parser]'s parsed snapshot is still valid: every file it has parsed exists
     * in [sourceFiles] with unchanged content. Unseen files are compatible (they parse on
     * demand). An empty snapshot (never parsed / stateless) is always compatible.
     */
    private fun snapshotCompatible(
        parser: KotlinParser,
        sourceFiles: Collection<File>,
    ): Boolean {
        val snapshot = parser.parsedSnapshot()
        if (snapshot.isEmpty()) return true
        val currentByPath = sourceFiles.associateBy { it.absolutePath }
        for ((path, hash) in snapshot) {
            val file = currentByPath[path] ?: return false
            val currentHash = runCatching { KotlinParser.sourceFileHash(file) }.getOrNull() ?: return false
            if (currentHash != hash) return false
        }
        return true
    }

    private fun evictOverflow() {
        while (entries.size > MAX_ENTRIES) {
            val lru = entries.values.filter { it.refs == 0 }.minByOrNull { it.lastUse } ?: return
            lru.retired = true
            entries.remove(lru.key)
            closeQuietly(lru)
        }
    }

    private fun closeQuietly(entry: Entry) {
        synchronized(this) { byParser.remove(entry.parser) }
        runCatching { entry.parser.close() }
    }

    /** Signature of a classpath for pool keys: sorted (path, size, lastModified) triples. */
    fun classpathSignature(classpath: Iterable<File>): String =
        classpath
            .map { "${it.absolutePath}:${it.length()}:${it.lastModified()}" }
            .sorted()
            .joinToString(";")

    /**
     * The classpath with every JAR replaced by a content-stable COPY in the temp dir. A
     * pooled parser holds its jars OPEN (the reflection URLClassLoader and K1's jar VFS)
     * for the daemon's lifetime — over the ORIGINAL files that pins a dependency project's
     * `build/libs` jars and fails its `clean` on Windows. Copies are keyed by
     * (path, size, lastModified) and shared across parsers; class directories pass
     * through untouched (they are opened per read, never pinned). No-op when pooling is
     * disabled — the parser then closes with the task, releasing the originals.
     */
    fun stableClasspath(
        classpath: Iterable<File>,
        /** Copy even with pooling off — for any other long-lived parser (a `dev` watch session). */
        always: Boolean = false,
    ): List<File> {
        if (!enabled && !always) return classpath.toList()
        return classpath.map { entry ->
            if (!entry.isFile || !entry.name.endsWith(".jar")) return@map entry
            val key = "${entry.absolutePath}:${entry.length()}:${entry.lastModified()}"
            jarCopies[key]?.takeIf { it.isFile && it.length() == entry.length() }?.let { return@map it }
            synchronized(jarCopies) {
                jarCopies[key]?.takeIf { it.isFile && it.length() == entry.length() }?.let { return@map it }
                val dir = File(System.getProperty("java.io.tmpdir"), "ktox-warm-jars").apply { mkdirs() }
                // <source path>-<version>-<name>: a rebuilt jar gets a new copy, and only earlier
                // copies of the SAME source jar are pruned — two projects' `shared.jar` never meet.
                val pathTag = Integer.toHexString(entry.absolutePath.hashCode())
                val versionTag = Integer.toHexString("${entry.length()}:${entry.lastModified()}".hashCode())
                val copy = File(dir, "$pathTag-$versionTag-${entry.name}")
                if (!copy.isFile || copy.length() != entry.length()) entry.copyTo(copy, overwrite = true)
                // A copy still open elsewhere refuses to delete and simply stays.
                dir.listFiles()?.forEach { old ->
                    if (old != copy && old.name.startsWith("$pathTag-") && old.name.endsWith("-${entry.name}")) runCatching { old.delete() }
                }
                jarCopies[key] = copy
                copy
            }
        }
    }

    private val jarCopies = java.util.concurrent.ConcurrentHashMap<String, File>()

    /** Pool diagnostics under `-Dktox.timing=true` — reuse is invisible without them. */
    private fun log(message: String) {
        if (KtoxTiming.enabled) System.err.println("[ktox-warm] $message")
    }
}
