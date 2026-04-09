package com.isycat.ktox.js.gradle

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
 * flag switches between standard ES-module output and V8/Panorama output.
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

        // Delegate the common pipeline (JAR extraction, @KtoxLibrarySource handling,
        // stale-file deletion, descriptor generation) to KtoxTranspileRunner.
        // toRunnerParams() converts the Gradle-managed WorkParameters into the
        // plain Params struct used by the runner.
        KtoxTranspileRunner.run(p.toRunnerParams()) { parsedFiles, filesToProcess ->
            if (filesToProcess.isEmpty()) return@run

            val allKtFiles = parsedFiles.keys.toList()
            val transpiler = KotlinToJsTranspiler(p.classpath.files, useV8 = v8, envConfig = envConfig)
            transpiler.use {
                // Copy companion stdlib libs (e.g. ktox_sequence.js) that are actually
                // referenced by the source.  This mirrors the Lua work action's approach
                // for companion-library deployment.  On full builds, always overwrite so
                // an updated lib is deployed; on incremental builds, copy only when the
                // file is absent (e.g. first use of sequenceOf after a previous build that
                // did not need it).
                if (p.copyKtoxLib.get()) {
                    val neededLibs = transpiler.detectStdlibLibs(parsedFiles.values)
                    for (lib in neededLibs) {
                        val libFile = File(outDir, "$lib.js")
                        if (!p.incremental.get() || !libFile.exists()) {
                            TranspileJsWorkAction::class.java.classLoader
                                .getResourceAsStream("$lib.js")
                                ?.use { stream -> libFile.outputStream().use { stream.copyTo(it) } }
                        }
                    }
                }

                // Build the symbol index from ALL source files so that cross-file
                // import paths in the transpiled output remain correct even when only
                // a subset of files is being re-transpiled incrementally.
                val symbolIndex = transpiler.buildSymbolIndex(allKtFiles, sourceDirs, rootPkg)
                filesToProcess.forEach { ktFile ->
                    try {
                        val relativePath = KtoxTranspileTask.resolveRelativePath(ktFile, sourceDirs, rootPkg)
                        val result =
                            transpiler.transpileWithMapping(
                                ktFile,
                                skipPackages,
                                rootPkg,
                                symbolIndex,
                                allKtFiles,
                            )
                        if (result.content.isNotBlank()) {
                            val jsRelative = relativePath.removeSuffix(".kt") + ".js"
                            val outFile = File(outDir, jsRelative)
                            outFile.parentFile?.mkdirs()
                            outFile.writeText(result.content)
                        }
                    } catch (e: Exception) {
                        logger.warn("Failed to transpile ${ktFile.absolutePath}: ${e.message}")
                    }
                }
            }
        }
    }
}
