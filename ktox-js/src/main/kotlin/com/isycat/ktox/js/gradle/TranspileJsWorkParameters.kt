package com.isycat.ktox.js.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileWorkParameters
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

/**
 * [WorkParameters][org.gradle.workers.WorkParameters] for [TranspileJsWorkAction] —
 * extends the shared base with JS-specific inputs.
 *
 * All properties are populated by [TranspileKotlinToJsTask.submitWork] and are
 * available inside the isolated worker classloader that runs
 * [TranspileJsWorkAction.execute].
 */
interface TranspileJsWorkParameters : KtoxTranspileWorkParameters {
    /**
     * Import FQN prefixes that should NOT generate an ES-module `import`
     * statement in the transpiled output.
     */
    val skipImportPackages: SetProperty<String>

    /**
     * When `true`, the V8 inline-script target transpiler is used (no module imports).
     * Defaults to `false` (standard ES-module output).
     */
    val useV8Target: Property<Boolean>

    /**
     * JS function name emitted for Kotlin's `println(...)`.
     * Defaults to `console.log`; consumer plugins override it for their environment.
     */
    val printlnFunctionName: Property<String>

    /**
     * JS function name emitted for Kotlin's `print(...)`.
     * Defaults to `process.stdout.write`; consumer plugins override it for their environment.
     */
    val printFunctionName: Property<String>

    /**
     * When `true`, emit ES2020+ `?.` optional-chaining syntax for safe calls.
     * When `false` (the default), emit ternary expressions for pre-ES2020 compatibility.
     * Older embedded V8s do not support optional chaining; such consumers keep this `false`.
     */
    val useOptionalChaining: Property<Boolean>

    /**
     * Extra companion library base names (without extension) to always copy into the
     * output directory when [copyKtoxLib] is `true`, regardless of source content.
     *
     * Consumer plugins add their environment's companion runtime libs here so they deploy
     * alongside every build.  Plain `ktox-js` / `ktox-js-v8` projects leave this empty so
     * that no environment-specific code is shipped.
     */
    val additionalCompanionLibs: SetProperty<String>
}
