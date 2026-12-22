package com.isycat.ktox.js.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.core.gradle.KtoxTranspileWork
import com.isycat.ktox.core.gradle.toRunnerParams
import com.isycat.ktox.js.JsEnvConfig
import com.isycat.ktox.js.KotlinToJsTranspiler

/**
 * Performs one Kotlin-to-JavaScript transpilation, in a loader whose classpath
 * [com.isycat.ktox.core.gradle.KtoxPluginSupport.wireWorkerClasspath] assembled: the ktox plugin JARs and
 * `kotlin-compiler-embeddable`, which the plugin's own class loader does not have. [TranspileJsWorkAction] is what
 * Gradle runs, and names this class there.
 *
 * ## Pipeline
 * This work delegates the common steps (JAR extraction, `@KtoxLibrarySource`
 * handling, descriptor generation) to [KtoxTranspileRunner.run] and the JS emission to
 * [JsTranspileStep] — the step the `dev` watch session runs as well.  The [useV8Target]
 * flag switches between standard ES-module output and V8 inline-script output.
 */
class TranspileJsWork : KtoxTranspileWork<TranspileJsWorkParameters> {
    override fun execute(parameters: TranspileJsWorkParameters) {
        val p = parameters
        val v8 = p.useV8Target.get()
        val envConfig =
            JsEnvConfig(
                printlnFunctionName = p.printlnFunctionName.get(),
                printFunctionName = p.printFunctionName.get(),
                useOptionalChaining = p.useOptionalChaining.get(),
            )
        val options =
            JsTranspileStep.Options(
                sourceDirs = p.sourceDirectories.files,
                outDir = p.outputDirectory.get().asFile,
                rootNamespace = p.rootNamespace.get(),
                skipImportPackages = p.skipImportPackages.get(),
                classpath = p.classpath.files,
            )

        // Companion lib detection is handled centrally by KtoxTranspileRunner (step 0.5).
        // The runner calls detectCompanionLibs with the parsed files and copies the result
        // into the output directory — no per-language duplication here.
        val extraLibs = p.additionalCompanionLibs.get()
        KtoxTranspileRunner.run(
            p.toRunnerParams(
                kotlinRuntime = KotlinToJsTranspiler.KOTLIN_RUNTIME,
                detectCompanionLibs = { parsedFiles ->
                    KotlinToJsTranspiler.detectStdlibLibs(parsedFiles) + extraLibs
                },
            ),
        ) { parsedFiles, filesToProcess ->
            if (filesToProcess.isEmpty()) return@run

            // The language transpiler never parses (it operates on the runner's PSI) — a
            // stateless environment + classpath loader, pooled per configuration (#44).
            val transpilerKey =
                "js|${com.isycat.ktox.core.KtoxWarmPool.classpathSignature(p.classpath.files)}|" +
                    "$v8|${p.failOnUnsupported.get()}|$envConfig"
            val transpiler =
                com.isycat.ktox.core.KtoxWarmPool.acquire(transpilerKey, emptyList()) {
                    // Stable jar copies: a pooled transpiler must never pin a dependency
                    // project's build/libs jar (its clean would fail on Windows).
                    KotlinToJsTranspiler(
                        com.isycat.ktox.core.KtoxWarmPool.stableClasspath(p.classpath.files),
                        useV8 = v8,
                        envConfig = envConfig,
                        failOnUnsupported = p.failOnUnsupported.get(),
                    )
                }
            try {
                JsTranspileStep.run(transpiler, parsedFiles, filesToProcess, options)
            } finally {
                com.isycat.ktox.core.KtoxWarmPool.release(transpiler)
            }
        }
    }
}
