package com.isycat.ktox.js.gradle

import com.isycat.ktox.core.KtoxUnsupportedException
import com.isycat.ktox.core.KtoxLibrarySources
import com.isycat.ktox.core.LanguageType
import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.core.gradle.KtoxTranspileTask
import com.isycat.ktox.core.gradle.toRunnerParams
import com.isycat.ktox.js.JsEnvConfig
import com.isycat.ktox.js.KotlinToJsTranspiler
import org.gradle.api.logging.Logging
import org.gradle.workers.WorkAction
import java.io.File

/**
 * Classloader-isolated worker that performs Kotlin-to-JavaScript transpilation.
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
 * JS-specific lambda that drives [KotlinToJsTranspiler].  The [useV8Target]
 * flag switches between standard ES-module output and V8 inline-script output.
 */
abstract class TranspileJsWorkAction : WorkAction<TranspileJsWorkParameters> {
    private val logger = Logging.getLogger(TranspileJsWorkAction::class.java)

    override fun execute() {
        val p = parameters
        val sourceDirs = p.sourceDirectories.files
        val outDir = p.outputDirectory.get().asFile
        val rootPkg = p.rootNamespace.get()
        val skipPackages = p.skipImportPackages.get()
        val v8 = p.useV8Target.get()
        val envConfig = JsEnvConfig(
            printlnFunctionName = p.printlnFunctionName.get(),
            printFunctionName = p.printFunctionName.get(),
            useOptionalChaining = p.useOptionalChaining.get(),
        )

        // Companion lib detection is handled centrally by KtoxTranspileRunner (step 0.5).
        // The runner calls detectCompanionLibs with the parsed files and copies the result
        // into the output directory — no per-language duplication here.
        val extraLibs = p.additionalCompanionLibs.get()
        KtoxTranspileRunner.run(
            p.toRunnerParams(detectCompanionLibs = { parsedFiles ->
                KotlinToJsTranspiler.detectStdlibLibs(parsedFiles) + extraLibs
            }).copy(lowercaseOutputPaths = v8),
        ) { parsedFiles, filesToProcess ->
            if (filesToProcess.isEmpty()) return@run

            val allKtFiles = parsedFiles.keys.toList()
            val allParsedList = parsedFiles.values.toList()
            val transpiler = KotlinToJsTranspiler(p.classpath.files, useV8 = v8, envConfig = envConfig, failOnUnsupported = p.failOnUnsupported.get())
            transpiler.use {
                // Build the symbol index from ALL source files so that cross-file
                // import paths in the transpiled output remain correct even when only
                // a subset of files is being re-transpiled incrementally.
                // Merge the library symbol index so that library imports resolve to the
                // correct path even when the file name differs from the FQN default.
                val projectSymbolIndex = transpiler.buildSymbolIndex(allKtFiles, sourceDirs, rootPkg)
                val librarySymbolIndex = KtoxLibrarySources.readLibrarySymbolIndex(
                    LanguageType(p.languageId.get()),
                    p.classpath.files,
                )
                val symbolIndex = projectSymbolIndex + librarySymbolIndex
                filesToProcess.forEach { ktFile ->
                    try {
                        val parsedKtFile = parsedFiles[ktFile] ?: return@forEach
                        val relativePath = KtoxTranspileTask.resolveRelativePath(ktFile, sourceDirs, rootPkg)
                        val result =
                            transpiler.transpileWithMapping(
                                parsedKtFile,
                                skipPackages,
                                rootPkg,
                                symbolIndex,
                                allParsedList,
                            )
                        // V8 (panorama) output paths are LOWERCASED: Valve's resourcecompiler
                        // is case-sensitive about content paths, and forcing lowercase at
                        // emission frees the Kotlin SOURCE files to use idiomatic PascalCase.
                        val jsRelative = (relativePath.removeSuffix(".kt") + ".js")
                            .let { if (p.useV8Target.getOrElse(false)) it.lowercase() else it }
                        val outFile = File(outDir, jsRelative)
                        if (result.content.isNotBlank()) {
                            outFile.parentFile?.mkdirs()
                            outFile.writeText(result.content)
                        } else if (outFile.exists()) {
                            // The source now emits nothing - its previous output is stale.
                            outFile.delete()
                        }
                    } catch (e: KtoxUnsupportedException) {
                        throw e
                    } catch (e: Exception) {
                        logger.warn("Failed to transpile ${ktFile.absolutePath}: ${e.message}")
                    }
                }
            }
        }
    }
}
