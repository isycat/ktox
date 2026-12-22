package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileWorkParameters
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

/**
 * [WorkParameters][org.gradle.workers.WorkParameters] for [TranspileLuaWorkAction] —
 * extends the shared base with Lua-specific inputs.
 *
 * All properties are populated by [TranspileKotlinToLuaTask.submitWork] and are
 * available inside the worker's class loader that runs
 * [TranspileLuaWork.execute].
 */
interface TranspileLuaWorkParameters : KtoxTranspileWorkParameters {
    /**
     * Import FQN prefixes that should NOT generate a `require()` call in the
     * transpiled output.  Typically includes Kotlin stdlib and ktox runtime packages.
     */
    val skipRequirePackages: SetProperty<String>

    /**
     * When `true`, a `mappings.yaml` source-map file is written into the output
     * directory (full builds only).  Off by default.
     */
    val writeMappingsYaml: Property<Boolean>

    /**
     * When `true` (the default), LuaLS type annotation comments (`---@class`,
     * `---@param`, etc.) are emitted in the generated Lua.  The system property
     * `-Dktox.lua.emitLuaLsAnnotations=false` always overrides this.
     */
    val emitLuaLsAnnotations: Property<Boolean>


    /**
     * Target Lua language version (a [com.isycat.ktox.lua.transpiler.LuaVersion]'s name), selecting how integer bitwise operators are emitted
     * (`LUA_5_1`, `bit` library form, `LUA_5_3`, native operators).
     */
    val luaVersion: Property<String>
}
