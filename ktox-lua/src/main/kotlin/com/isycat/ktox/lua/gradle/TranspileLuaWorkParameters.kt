package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileWorkParameters
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

/**
 * [WorkParameters][org.gradle.workers.WorkParameters] for [TranspileLuaWorkAction] —
 * extends the shared base with Lua-specific inputs.
 */
interface TranspileLuaWorkParameters : KtoxTranspileWorkParameters {
    val includePackages: ListProperty<String>
    val skipRequirePackages: SetProperty<String>
    val copyKtoxLib: Property<Boolean>
    val writeMappingsYaml: Property<Boolean>
    val emitLuaLsAnnotations: Property<Boolean>
}
