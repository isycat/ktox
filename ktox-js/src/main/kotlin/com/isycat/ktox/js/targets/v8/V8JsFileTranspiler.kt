package com.isycat.ktox.js.targets.v8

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
 * - [skipImportPackages] skips Dota/Panorama engine packages by default
 */
class V8JsFileTranspiler(
    file: KtFile,
    skipImportPackages: Set<String> = DEFAULT_V8_SKIP_PACKAGES,
    rootNamespace: String = "",
    symbolIndex: Map<String, String> = emptyMap(),
    allFiles: List<KtFile> = listOf(file),
) : JsFileTranspiler(file, skipImportPackages, rootNamespace, symbolIndex, allFiles) {

    override val moduleSystem: JsModuleSystem = JsModuleSystem.None

    companion object {
        /**
         * Default packages to skip when targeting Dota 2 Panorama (V8).
         * All Dota/Panorama globals are provided by the engine; no import needed.
         */
        val DEFAULT_V8_SKIP_PACKAGES: Set<String> = JsFileTranspiler.DEFAULT_SKIP_IMPORT_PACKAGES +
            setOf(
                "dota.",
                "panorama.",
            )
    }
}
