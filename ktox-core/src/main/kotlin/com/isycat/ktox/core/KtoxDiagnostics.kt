package com.isycat.ktox.core

/**
 * The transpiler's non-fatal finding channel. A warning is a construct that transpiles cleanly
 * but carries a runtime hazard the author should know about (e.g. an `as?` no runtime can
 * check); anything that cannot transpile correctly stays a [KtoxUnsupportedException].
 *
 * The consumer is pluggable so tests can capture warnings; the default goes through [KtoxLog], which
 * is gradle's own logger inside a build and the dev runtime's console under `dev` - a warning printed
 * to raw stderr reached the first and not the second.
 */
object KtoxDiagnostics {
    @Volatile
    var consumer: (String) -> Unit = { KtoxLog.warn(it) }

    fun warn(message: String) = consumer(message)

    /** [message], located at [element] the way every ktox diagnostic is. */
    fun warnAt(
        element: org.jetbrains.kotlin.psi.KtElement,
        message: String,
    ) = warn(message + "\n  At: " + KtoxUnsupportedException.locationOf(element))
}
