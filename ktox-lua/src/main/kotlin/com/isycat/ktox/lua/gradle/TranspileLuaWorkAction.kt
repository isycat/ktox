package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileWorkAction

/**
 * The Gradle side of the Kotlin-to-Lua transpile: [TranspileLuaWork] on the task's parameters, in a loader that has the
 * Kotlin compiler.
 */
abstract class TranspileLuaWorkAction :
    KtoxTranspileWorkAction<TranspileLuaWorkParameters>(
        "com.isycat.ktox.lua.gradle.TranspileLuaWork",
        TranspileLuaWorkParameters::class.java,
    )
