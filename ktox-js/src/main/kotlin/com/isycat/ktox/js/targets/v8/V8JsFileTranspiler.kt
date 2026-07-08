package com.isycat.ktox.js.targets.v8

import com.isycat.ktox.js.JsEnvConfig
import com.isycat.ktox.js.transpiler.JsFileTranspiler
import com.isycat.ktox.js.transpiler.JsModuleSystem
import org.jetbrains.kotlin.psi.KtFile

/**
 * JavaScript file transpiler targeting embedded V8 engines (inline-script UI systems).
 *
 * The JS files are loaded as **inline scripts** — there is no module system.
 * All global engine bindings are already provided by the V8 embedding; references
 * to them should use `@NativeName` (for renamed globals) or `@ReplaceReferencesWithLiteral`
 * (for constant-style access).  Both are handled automatically by `ktox-core`.
 *
 * V8-specific overrides:
 * - [moduleSystem] = [JsModuleSystem.None] (no `import`/`require` emitted)
 *
 * Environment-specific concerns (e.g. remapping `println`) are supplied via
 * [envConfig] by the consumer plugin rather than being hard-coded here.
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

    // No auto-call of top-level `main()`: an inline-script entry point runs from a host callback
    // (which DOES fire), in that layout's own JS context — never as code on script import.
}
