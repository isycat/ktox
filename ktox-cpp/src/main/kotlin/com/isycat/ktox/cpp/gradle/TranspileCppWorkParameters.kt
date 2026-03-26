package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileWorkParameters
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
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
    /** Package prefixes to limit transpilation (empty = transpile all packages). */
    val includePackages: ListProperty<String>

    /**
     * Include-path prefixes that should NOT generate a `#include` directive in
     * the generated C++ header files.
     */
    val skipIncludePackages: SetProperty<String>

    /**
     * When `true` (the default), `ktox-lib.hpp` is copied into the output
     * directory alongside the generated `.hpp` files.
     */
    val copyKtoxLib: Property<Boolean>
}
