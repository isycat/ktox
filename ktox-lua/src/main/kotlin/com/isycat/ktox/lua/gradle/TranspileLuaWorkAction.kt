package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.core.gradle.toRunnerParams
import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.gradle.api.logging.Logging
import org.gradle.workers.WorkAction

/**
 * Classloader-isolated worker that performs Kotlin-to-Lua transpilation.
 *
 * ## Classloader isolation
 * This class runs inside a Gradle worker process whose classpath is assembled
 * by [KtoxPluginSupport.wireWorkerClasspath].  That classpath contains:
 * - **ktox plugin JARs** (obtained via classloader reflection at plugin-apply time)
 * - **`kotlin-compiler-embeddable`** (resolved via a detached Gradle configuration)
 *
 * Because KCE is only on the *worker's* classpath — never on the plugin's build
 * classpath — the Kotlin Gradle Plugin's "duplicate artifact" warning is
 * eliminated.  At the same time, PSI parsing works correctly because KCE is
 * present in the worker's classloader at task-execution time.
 *
 * ## Pipeline
 * This action delegates the common steps (JAR extraction, `@KtoxLibrarySource`
 * handling, descriptor generation) to [KtoxTranspileRunner.run] and the Lua emission
 * to [LuaTranspileStep] — the step the `dev` watch session runs as well.
 */
abstract class TranspileLuaWorkAction : WorkAction<TranspileLuaWorkParameters> {
    private val logger = Logging.getLogger(TranspileLuaWorkAction::class.java)

    override fun execute() {
        val p = parameters
        val incremental = p.incremental.get()
        val options =
            LuaTranspileStep.Options(
                sourceDirs = p.sourceDirectories.files,
                outDir = p.outputDirectory.get().asFile,
                rootNamespace = p.rootNamespace.get(),
                skipRequirePackages = p.skipRequirePackages.get(),
                classpath = p.classpath.files,
                emitLuaLsAnnotations = p.emitLuaLsAnnotations.get(),
                writeMappingsYaml = p.writeMappingsYaml.get(),
            )

        // Companion lib detection is handled centrally by KtoxTranspileRunner (step 0.5).
        // The runner calls detectCompanionLibs with the parsed files and copies the result
        // into the output directory — no per-language duplication here.
        KtoxTranspileRunner.run(
            p.toRunnerParams(
                kotlinRuntime = KotlinToLuaTranspiler.KOTLIN_RUNTIME,
                detectCompanionLibs = { parsedFiles ->
                    KotlinToLuaTranspiler.detectStdlibLibs(parsedFiles)
                },
                // Also deploy runtime libs required by extracted library `.lua` (and other
                // transpiled output), not just the current module's Kotlin sources.
                detectDeployedLibs = { outDir ->
                    KotlinToLuaTranspiler.detectDeployedRuntimeLibs(outDir)
                },
            ),
        ) { parsedFiles, filesToProcess ->
            if (filesToProcess.isEmpty()) return@run

            // The language transpiler never parses (it operates on the runner's PSI) — a
            // stateless environment + classpath loader, pooled per configuration (#44).
            val transpilerKey =
                "lua|${com.isycat.ktox.core.KtoxWarmPool.classpathSignature(p.classpath.files)}|" +
                    "${p.failOnUnsupported.get()}|${p.luaVersion.get()}"
            val transpiler =
                com.isycat.ktox.core.KtoxWarmPool.acquire(transpilerKey, emptyList()) {
                    // Stable jar copies: a pooled transpiler must never pin a dependency
                    // project's build/libs jar (its clean would fail on Windows).
                    KotlinToLuaTranspiler(
                        com.isycat.ktox.core.KtoxWarmPool.stableClasspath(p.classpath.files),
                        failOnUnsupported = p.failOnUnsupported.get(),
                        luaVersion = p.luaVersion.get(),
                    )
                }
            try {
                LuaTranspileStep.run(transpiler, parsedFiles, filesToProcess, incremental, options)
            } finally {
                com.isycat.ktox.core.KtoxWarmPool.release(transpiler)
            }
        }
    }
}
