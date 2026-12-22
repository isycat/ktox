package com.isycat.ktox.core

/**
 * Opt-in phase timing for the transpile pipeline: run any build with `-Dktox.timing=true`
 * (or `-Dktox.timing`) and each labelled phase prints `[ktox-timing] <label>: <ms>ms` to
 * stderr. Zero overhead when off beyond a nanoTime read.
 */
object KtoxTiming {
    val enabled: Boolean = System.getProperty("ktox.timing") != null

    /** Logs the duration since [startedNanos] under [label] when timing is enabled. */
    fun log(
        startedNanos: Long,
        label: String,
    ) {
        if (!enabled) return
        val ms = (System.nanoTime() - startedNanos) / 1_000_000
        System.err.println("[ktox-timing] $label: ${ms}ms")
    }

    /** Runs [block], logging its duration under [label] when timing is enabled. */
    inline fun <T> measure(
        label: String,
        block: () -> T,
    ): T {
        val started = System.nanoTime()
        return block().also { log(started, label) }
    }

    private val counters =
        java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private val callCounts =
        java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

    /** Accumulates [block]'s duration under [label]; totals print via [dumpCounters]. */
    inline fun <T> count(
        label: String,
        block: () -> T,
    ): T {
        if (!enabled) return block()
        val started = System.nanoTime()
        return block().also { add(label, System.nanoTime() - started) }
    }

    fun add(
        label: String,
        nanos: Long,
    ) {
        if (!enabled) return
        counters.computeIfAbsent(label) { java.util.concurrent.atomic.AtomicLong() }.addAndGet(nanos)
        callCounts.computeIfAbsent(label) { java.util.concurrent.atomic.AtomicLong() }.incrementAndGet()
    }

    /** Prints and resets all accumulated counters (call at the end of a task). */
    fun dumpCounters(prefix: String) {
        if (!enabled || counters.isEmpty()) return
        val lines =
            counters.entries
                .sortedByDescending { it.value.get() }
                .joinToString("\n") {
                    val calls = callCounts[it.key]?.get() ?: 0
                    "[ktox-timing]   ${it.key}: ${it.value.get() / 1_000_000}ms over $calls calls"
                }
        System.err.println("[ktox-timing] $prefix cumulative:\n$lines")
        counters.clear()
        callCounts.clear()
    }
}
