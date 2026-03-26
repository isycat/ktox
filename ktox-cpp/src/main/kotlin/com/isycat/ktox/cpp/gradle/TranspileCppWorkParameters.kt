package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileWorkParameters
import org.gradle.api.provider.SetProperty

/**
 * [WorkParameters][org.gradle.workers.WorkParameters] for [TranspileCppWorkAction] —
 * extends the shared base with C++-specific inputs.
 *
 * All properties are populated by [TranspileKotlinToCppTask.submitWork] and are
 * available inside the isolated worker classloader that runs
 * [TranspileCppWorkAction.execute].
 */
interface TranspileCppWorkParameters : KtoxTranspileWorkParameters {
    /**
     * Include-path prefixes that should NOT generate a `#include` directive in
     * the generated C++ header files.
     */
    val skipIncludePackages: SetProperty<String>
}
