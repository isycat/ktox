package com.isycat.ktox.js.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileWorkParameters
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

/**
 * [WorkParameters][org.gradle.workers.WorkParameters] for [TranspileJsWorkAction] —
 * extends the shared base with JS-specific inputs.
 */
interface TranspileJsWorkParameters : KtoxTranspileWorkParameters {
    val skipImportPackages: SetProperty<String>
    val useV8Target: Property<Boolean>
}
