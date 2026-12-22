package com.isycat.ktox.js.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileWorkAction

/**
 * The Gradle side of the Kotlin-to-JavaScript transpile: [TranspileJsWork] on the task's parameters, in a loader that has the
 * Kotlin compiler.
 */
abstract class TranspileJsWorkAction :
    KtoxTranspileWorkAction<TranspileJsWorkParameters>(
        "com.isycat.ktox.js.gradle.TranspileJsWork",
        TranspileJsWorkParameters::class.java,
    )
