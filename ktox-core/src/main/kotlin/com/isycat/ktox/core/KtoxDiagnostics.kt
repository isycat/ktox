package com.isycat.ktox.core

/**
 * The transpiler's non-fatal finding channel. A warning is a construct that transpiles cleanly
 * but carries a runtime hazard the author should know about (e.g. an `as?` no runtime can
 * check); anything that cannot transpile correctly stays a [KtoxUnsupportedException].
 *
 * The consumer is pluggable so tests can capture warnings; the default prints to stderr, which
 * gradle surfaces per task.
 */
object KtoxDiagnostics {
    @Volatile
    var consumer: (String) -> Unit = { System.err.println(it) }

    fun warn(message: String) = consumer(message)
}
