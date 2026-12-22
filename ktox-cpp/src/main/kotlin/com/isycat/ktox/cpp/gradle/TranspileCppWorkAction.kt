package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileWorkAction

/**
 * The Gradle side of the Kotlin-to-C++ transpile: [TranspileCppWork] on the task's parameters, in a loader that has the
 * Kotlin compiler.
 */
abstract class TranspileCppWorkAction :
    KtoxTranspileWorkAction<TranspileCppWorkParameters>(
        "com.isycat.ktox.cpp.gradle.TranspileCppWork",
        TranspileCppWorkParameters::class.java,
    )
