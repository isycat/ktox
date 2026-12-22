package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.core.gradle.KtoxTranspileWork
import com.isycat.ktox.core.gradle.toRunnerParams
import com.isycat.ktox.lua.KotlinToLuaTranspiler
import com.isycat.ktox.lua.transpiler.LuaVersion

/**
 * Performs one Kotlin-to-Lua transpilation, in a loader whose classpath
 * [com.isycat.ktox.core.gradle.KtoxPluginSupport.wireWorkerClasspath] assembled: the ktox plugin JARs and
 * `kotlin-compiler-embeddable`, which the plugin's own class loader does not have. [TranspileLuaWorkAction] is what
 * Gradle runs, and names this class there.
 *
 * ## Pipeline
 * This work delegates the common steps (JAR extraction, `@KtoxLibrarySource`
 * handling, descriptor generation) to [KtoxTranspileRunner.run] and the Lua emission
 * to [LuaTranspileStep] — the step the `dev` watch session runs as well.
 */
class TranspileLuaWork : KtoxTranspileWork<TranspileLuaWorkParameters> {
    override fun execute(parameters: TranspileLuaWorkParameters) {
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
                        luaVersion = LuaVersion.valueOf(p.luaVersion.get()),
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
