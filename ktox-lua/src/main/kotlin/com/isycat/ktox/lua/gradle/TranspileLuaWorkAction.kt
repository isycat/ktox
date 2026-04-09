package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import com.isycat.ktox.core.gradle.toRunnerParams
import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.gradle.api.logging.Logging
import org.gradle.workers.WorkAction
import java.io.File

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
 * handling, descriptor generation) to [KtoxTranspileRunner.run] and supplies a
 * Lua-specific lambda that drives [KotlinToLuaTranspiler].
 */
abstract class TranspileLuaWorkAction : WorkAction<TranspileLuaWorkParameters> {
    private val logger = Logging.getLogger(TranspileLuaWorkAction::class.java)

    override fun execute() {
        val p = parameters
        val sourceDirs = p.sourceDirectories.files
        val outDir = p.outputDirectory.get().asFile
        val rootPkg = p.rootNamespace.get()
        val skipPackages = p.skipRequirePackages.get()
        val incremental = p.incremental.get()

        // Delegate the common pipeline (step 0: ktox-lib copy, step 1: JAR extraction,
        // step 2: @KtoxLibrarySource handling, step 2.5: stale-file deletion,
        // step 2.6: includePackages filter, step 4: descriptor generation) to
        // KtoxTranspileRunner.  This action provides step 3 (Lua-specific transpilation)
        // via the lambda.  toRunnerParams() converts the Gradle-managed WorkParameters
        // into the plain Params struct used by the runner.
        KtoxTranspileRunner.run(p.toRunnerParams()) { parsedFiles, filesToProcess ->
            val transpiler = KotlinToLuaTranspiler(p.classpath.files)

            // Copy companion stdlib libs (e.g. ktox-collections.lua) that are
            // actually referenced by the source.  The primary ktox-lib.lua copy is
            // handled by KtoxTranspileRunner (step 0); this extra step discovers
            // which Lua-specific companion files are needed and copies those too.
            // On incremental builds, copy only when the file is absent so that the
            // first use of a sequence/collection helper after a prior build (which
            // did not need it) still deploys the companion lib.
            if (p.copyKtoxLib.get()) {
                val neededLibs = transpiler.detectStdlibLibs(parsedFiles.values.toList())
                for (lib in neededLibs) {
                    val libFile = File(outDir, "$lib.lua")
                    if (!incremental || !libFile.exists()) {
                        // Worker classloader has all ktox plugin JARs, including the one
                        // that bundles these companion .lua resources.
                        TranspileLuaWorkAction::class.java.classLoader
                            .getResourceAsStream("$lib.lua")
                            ?.use { stream -> libFile.outputStream().use { stream.copyTo(it) } }
                    }
                }
            }

            if (filesToProcess.isEmpty()) {
                transpiler.close()
                return@run
            }

            // luaRelativePath → (kotlinRelativePath, dense line-mapping list)
            val allMappings = mutableMapOf<String, Pair<String, List<Pair<Int, Int>>>>()

            transpiler.use {
                val allParsedList = parsedFiles.values.toList()

                // Build the cross-file symbol index from ALL parsed files so that
                // cross-file require() paths remain correct even during incremental
                // runs where only a subset of files is being re-transpiled.
                val symbolIndex =
                    transpiler.buildSymbolIndexFromParsed(
                        parsedFiles.entries.map { (f, ktf) -> f to ktf },
                        sourceDirs,
                        rootPkg,
                    )

                // filesToProcess is already filtered by includePackages (step 2.6 in runner)
                filesToProcess.forEach { sourceFile ->
                    try {
                        val ktFile = parsedFiles[sourceFile] ?: return@forEach
                        val relativePath =
                            KtoxTranspileTask.resolveRelativePath(
                                sourceFile,
                                sourceDirs,
                                rootPkg,
                            )
                        // The system property overrides the Gradle config for CI environments
                        // where annotations should be disabled globally without editing build scripts.
                        val effectiveEmitAnnotations =
                            System.getProperty("ktox.lua.emitLuaLsAnnotations")?.let { it != "false" }
                                ?: p.emitLuaLsAnnotations.get()
                        val result =
                            transpiler.transpileWithMapping(
                                ktFile,
                                skipPackages,
                                rootPkg,
                                symbolIndex,
                                relativePath,
                                allParsedList,
                                effectiveEmitAnnotations,
                            )
                        if (result.content.isNotBlank()) {
                            val luaRelative = relativePath.removeSuffix(".kt") + ".lua"
                            val outFile = File(outDir, luaRelative)
                            outFile.parentFile?.mkdirs()
                            outFile.writeText(result.content)
                            allMappings[luaRelative] = relativePath to result.mapping
                        }
                    } catch (e: Exception) {
                        logger.warn("Failed to transpile ${sourceFile.absolutePath}: ${e.message}")
                    }
                }
            }

            // Write the consolidated YAML source map only on full builds (an
            // incremental run would produce a partial map for deleted/renamed files
            // until the next full build, so we leave the existing file untouched).
            if (p.writeMappingsYaml.get() && !incremental) {
                TranspileKotlinToLuaTask.writeMappingsYaml(File(outDir, "mappings.yaml"), allMappings)
            }
        }
    }
}
