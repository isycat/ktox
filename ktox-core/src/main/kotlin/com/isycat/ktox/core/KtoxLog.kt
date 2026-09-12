package com.isycat.ktox.core

/**
 * Where the shared pipeline's messages go. Inside a Gradle build they reach Gradle's logger; the
 * `dev` watch runtime runs in its own JVM with no Gradle on the classpath and installs [sink].
 *
 * The Gradle side is reached only through [GradleLogger], a separate class the JVM loads on first
 * use — so a caller without Gradle never touches a Gradle type.
 */
object KtoxLog {
    enum class Level { INFO, LIFECYCLE, WARN, ERROR }

    /** Overrides the destination (the dev runtime's console). Null = Gradle's logger when present, else stderr. */
    @Volatile
    var sink: ((Level, String) -> Unit)? = null

    fun info(message: String) = emit(Level.INFO, message)

    fun lifecycle(message: String) = emit(Level.LIFECYCLE, message)

    fun warn(message: String) = emit(Level.WARN, message)

    fun error(message: String) = emit(Level.ERROR, message)

    private val gradlePresent: Boolean by lazy {
        runCatching { Class.forName("org.gradle.api.logging.Logging", false, KtoxLog::class.java.classLoader) }.isSuccess
    }

    private fun emit(
        level: Level,
        message: String,
    ) {
        sink?.let {
            it(level, message)
            return
        }
        if (gradlePresent && runCatching { GradleLogger.log(level, message) }.isSuccess) return
        if (level != Level.INFO) System.err.println(message)
    }

    private object GradleLogger {
        private val logger = org.gradle.api.logging.Logging.getLogger("ktox")

        fun log(
            level: Level,
            message: String,
        ) = when (level) {
            Level.INFO -> logger.info(message)
            Level.LIFECYCLE -> logger.lifecycle(message)
            Level.WARN -> logger.warn(message)
            Level.ERROR -> logger.error(message)
        }
    }
}
