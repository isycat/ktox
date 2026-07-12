package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.KtoxUnsupportedException
import com.isycat.ktox.core.LanguageType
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

        // Companion lib detection is handled centrally by KtoxTranspileRunner (step 0.5).
        // The runner calls detectCompanionLibs with the parsed files and copies the result
        // into the output directory — no per-language duplication here.
        KtoxTranspileRunner.run(
            p.toRunnerParams(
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
            val transpiler =
                KotlinToLuaTranspiler(
                    p.classpath.files,
                    failOnUnsupported = p.failOnUnsupported.get(),
                    luaVersion = p.luaVersion.get(),
                )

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
                val projectSymbolIndex =
                    transpiler.buildSymbolIndexFromParsed(
                        parsedFiles.entries.map { (f, ktf) -> f to ktf },
                        sourceDirs,
                        rootPkg,
                    )
                // Merge the library symbol index so that imports of library sources
                // (e.g. a top-level function in OnGameEvent.kt) resolve to the correct
                // require path even when the file name differs from the FQN default.
                val librarySymbolIndex =
                    KtoxLibrarySources.readLibrarySymbolIndex(
                        LanguageType(p.languageId.get()),
                        p.classpath.files,
                    )
                val symbolIndex = projectSymbolIndex + librarySymbolIndex

                // filesToProcess is already filtered by includePackages (step 2.6 in runner)
                val perFileMs = mutableListOf<Pair<Long, String>>()
                filesToProcess.forEach { sourceFile ->
                    val fileStarted = System.nanoTime()
                    try {
                        val ktFile = parsedFiles[sourceFile] ?: return@forEach
                        // (excludeFileAnnotations filtering happens in the shared runner - step 2.7.)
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
                        val luaRelative = relativePath.removeSuffix(".kt") + ".lua"
                        val outFile = File(outDir, luaRelative)
                        if (result.content.isNotBlank()) {
                            outFile.parentFile?.mkdirs()
                            outFile.writeText(result.content)
                            allMappings[luaRelative] = relativePath to result.mapping
                        } else if (outFile.exists()) {
                            // The source now emits nothing - its previous output is stale.
                            outFile.delete()
                        }
                    } catch (e: KtoxUnsupportedException) {
                        throw e
                    } catch (e: Exception) {
                        // A file that fails to transpile MUST fail the build: warning and continuing
                        // deploys an output with the file silently MISSING - every class in it is
                        // nil at runtime with no error pointing here.
                        throw RuntimeException("Failed to transpile ${sourceFile.absolutePath}: ${e.message}", e)
                    } finally {
                        if (com.isycat.ktox.core.KtoxTiming.enabled) {
                            perFileMs += (System.nanoTime() - fileStarted) / 1_000_000 to sourceFile.name
                        }
                    }
                }
                if (com.isycat.ktox.core.KtoxTiming.enabled && perFileMs.isNotEmpty()) {
                    val slowest =
                        perFileMs
                            .sortedByDescending { it.first }
                            .take(8)
                            .joinToString(", ") { (ms, name) -> "$name=${ms}ms" }
                    System.err.println("[ktox-timing] lua per-file total=${perFileMs.sumOf { it.first }}ms slowest: $slowest")
                    com.isycat.ktox.core.KtoxTiming.dumpCounters("lua")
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
