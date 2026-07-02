package com.isycat.ktox.js.targets.v8

import com.isycat.ktox.js.JsEnvConfig
import com.isycat.ktox.js.transpiler.JsFileTranspiler
import com.isycat.ktox.js.transpiler.JsModuleSystem
import org.jetbrains.kotlin.psi.KtFile

/**
 * JavaScript file transpiler targeting the V8 engine used by Dota 2's Panorama UI system.
 *
 * Panorama JS files are loaded as **inline scripts** — there is no module system.
 * All global Dota/Panorama bindings are already provided by the V8 engine; references
 * to them should use `@NativeName` (for renamed globals) or `@ReplaceReferencesWithLiteral`
 * (for constant-style access).  Both are handled automatically by `ktox-core`.
 *
 * V8-specific overrides:
 * - [moduleSystem] = [JsModuleSystem.None] (no `import`/`require` emitted)
 *
 * Panorama-specific concerns (e.g. mapping `println` to `$.Msg`) are supplied via
 * [envConfig] by the `ktox-panorama` plugin rather than being hard-coded here.
 */
open class V8JsFileTranspiler(
    file: KtFile,
    override val skipImportPackages: Set<String> = emptySet(),
    rootNamespace: String = "",
    symbolIndex: Map<String, String> = emptyMap(),
    allFiles: List<KtFile> = listOf(file),
    envConfig: JsEnvConfig = JsEnvConfig(),
    failOnUnsupported: Boolean = true,
) : JsFileTranspiler(file, skipImportPackages, rootNamespace, symbolIndex, allFiles, envConfig, failOnUnsupported) {
    override val moduleSystem: JsModuleSystem = JsModuleSystem.None

    // No auto-call of top-level `main()`: a Panorama entry point runs from a panel `onload`
    // (which DOES fire), in that layout's own JS context — never as code on script import.
}
