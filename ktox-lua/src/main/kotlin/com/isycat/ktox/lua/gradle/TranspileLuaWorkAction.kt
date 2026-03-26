package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.gradle.KtoxTranspileRunner
import com.isycat.ktox.core.gradle.KtoxTranspileTask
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
        val packageFilter = p.includePackages.get()
        val incremental = p.incremental.get()

        // Delegate the common pipeline (JAR extraction, @KtoxLibrarySource handling,
        // descriptor generation) to KtoxTranspileRunner.  The lambda below is
        // called with the pre-parsed KtFile map and the computed file sets.
        KtoxTranspileRunner.run(
            params = KtoxTranspileRunner.Params(
                allSourceFiles = p.allSourceFiles.files,
                changedFiles = p.changedFiles.files,
                removedFiles = p.removedFiles.files,
                incremental = incremental,
                classpath = p.classpath.files,
                sourceDirs = sourceDirs,
                outDir = outDir,
                libResDir = p.libraryResourcesDirectory.orNull?.asFile,
                rootNamespace = rootPkg,
                languageId = p.languageId.get(),
                outputFileExtension = p.outputFileExtension.get(),
                temporaryDir = File(p.temporaryDirPath.get()),
            ),
        ) { parsedFiles, filesToProcess, filesToRemove ->
            // Remove stale output files for Kotlin sources that were deleted.
            for (removed in filesToRemove) {
                val relativePath = KtoxTranspileTask.resolveRelativePath(removed, sourceDirs, rootPkg)
                val luaFile = File(outDir, relativePath.removeSuffix(".kt") + ".lua")
                if (luaFile.exists() && !luaFile.delete()) {
                    logger.warn("Failed to delete stale output file: ${luaFile.absolutePath}")
                }
            }

            val transpiler = KotlinToLuaTranspiler(p.classpath.files)

            // Copy ktox-lib.lua on every full build, and on incremental builds if
            // the file is missing (e.g. after a clean that didn't touch sources).
            if (p.copyKtoxLib.get() && (!incremental || !File(outDir, "ktox-lib.lua").exists())) {
                // Use the worker's classloader — this is the one that has ktox plugin
                // JARs on its classpath, where ktox-lib.lua is bundled as a resource.
                TranspileLuaWorkAction::class.java.classLoader
                    .getResourceAsStream("ktox-lib.lua")
                    ?.use { stream -> File(outDir, "ktox-lib.lua").outputStream().use { stream.copyTo(it) } }
            }

            if (filesToProcess.isEmpty()) {
                transpiler.close()
                return@run
            }

            // luaRelativePath → (kotlinRelativePath, dense line-mapping list)
            val allMappings = mutableMapOf<String, Pair<String, List<Pair<Int, Int>>>>()

            transpiler.use {
                val allParsedList = parsedFiles.values.toList()

                // On full builds, detect and copy any stdlib companion libs that are
                // actually referenced by the source (e.g. ktox-collections.lua).
                if (p.copyKtoxLib.get() && !incremental) {
                    val neededLibs = transpiler.detectStdlibLibs(allParsedList)
                    for (lib in neededLibs) {
                        TranspileLuaWorkAction::class.java.classLoader
                            .getResourceAsStream("$lib.lua")
                            ?.use { stream -> File(outDir, "$lib.lua").outputStream().use { stream.copyTo(it) } }
                    }
                }

                // Build the cross-file symbol index from ALL parsed files so that
                // cross-file require() paths remain correct even during incremental
                // runs where only a subset of files is being re-transpiled.
                val symbolIndex = transpiler.buildSymbolIndexFromParsed(
                    parsedFiles.entries.map { (f, ktf) -> f to ktf },
                    sourceDirs,
                    rootPkg,
                )

                filesToProcess.forEach { sourceFile ->
                    try {
                        val ktFile = parsedFiles[sourceFile] ?: return@forEach
                        val pkg = ktFile.packageFqName.asString()
                        // Honour the includePackages filter (empty = no filter).
                        if (packageFilter.isNotEmpty() && packageFilter.none { pkg.startsWith(it) }) return@forEach

                        val relativePath = KtoxTranspileTask.resolveRelativePath(sourceFile, sourceDirs, rootPkg)
                        // The system property overrides the Gradle config for CI environments
                        // where annotations should be disabled globally without editing build scripts.
                        val effectiveEmitAnnotations =
                            System.getProperty("ktox.lua.emitLuaLsAnnotations")?.let { it != "false" }
                                ?: p.emitLuaLsAnnotations.get()
                        val result = transpiler.transpileWithMapping(
                            ktFile, skipPackages, rootPkg, symbolIndex, relativePath, allParsedList, effectiveEmitAnnotations,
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
