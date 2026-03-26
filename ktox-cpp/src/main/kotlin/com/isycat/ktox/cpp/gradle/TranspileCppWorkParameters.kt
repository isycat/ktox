package com.isycat.ktox.cpp.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileWorkParameters
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

/**
 * [WorkParameters][org.gradle.workers.WorkParameters] for [TranspileCppWorkAction] —
 * extends the shared base with C++-specific inputs.
 */
interface TranspileCppWorkParameters : KtoxTranspileWorkParameters {
    val includePackages: ListProperty<String>
    val skipIncludePackages: SetProperty<String>
    val copyKtoxLib: Property<Boolean>
}
