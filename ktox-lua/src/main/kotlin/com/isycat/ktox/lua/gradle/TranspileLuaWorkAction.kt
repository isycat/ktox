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
 * Runs inside a Gradle classloader-isolated worker whose classpath includes both
 * the ktox plugin JARs and `kotlin-compiler-embeddable`, keeping KCE off the
 * plugin's own build classpath and resolving the KGP duplicate-artifact warning.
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
            // Delete output files for removed Kotlin sources.
            for (removed in filesToRemove) {
                val relativePath = KtoxTranspileTask.resolveRelativePath(removed, sourceDirs, rootPkg)
                val luaFile = File(outDir, relativePath.removeSuffix(".kt") + ".lua")
                if (luaFile.exists() && !luaFile.delete()) {
                    logger.warn("Failed to delete stale output file: ${luaFile.absolutePath}")
                }
            }

            val transpiler = KotlinToLuaTranspiler(p.classpath.files)

            if (p.copyKtoxLib.get() && (!incremental || !File(outDir, "ktox-lib.lua").exists())) {
                TranspileLuaWorkAction::class.java.classLoader
                    .getResourceAsStream("ktox-lib.lua")
                    ?.use { stream -> File(outDir, "ktox-lib.lua").outputStream().use { stream.copyTo(it) } }
            }

            if (filesToProcess.isEmpty()) {
                transpiler.close()
                return@run
            }

            val allMappings = mutableMapOf<String, Pair<String, List<Pair<Int, Int>>>>()

            transpiler.use {
                val allParsedList = parsedFiles.values.toList()

                if (p.copyKtoxLib.get() && !incremental) {
                    val neededLibs = transpiler.detectStdlibLibs(allParsedList)
                    for (lib in neededLibs) {
                        TranspileLuaWorkAction::class.java.classLoader
                            .getResourceAsStream("$lib.lua")
                            ?.use { stream -> File(outDir, "$lib.lua").outputStream().use { stream.copyTo(it) } }
                    }
                }

                val symbolIndex = transpiler.buildSymbolIndexFromParsed(
                    parsedFiles.entries.map { (f, ktf) -> f to ktf },
                    sourceDirs,
                    rootPkg,
                )

                filesToProcess.forEach { sourceFile ->
                    try {
                        val ktFile = parsedFiles[sourceFile] ?: return@forEach
                        val pkg = ktFile.packageFqName.asString()
                        if (packageFilter.isNotEmpty() && packageFilter.none { pkg.startsWith(it) }) return@forEach

                        val relativePath = KtoxTranspileTask.resolveRelativePath(sourceFile, sourceDirs, rootPkg)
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

            if (p.writeMappingsYaml.get() && !incremental) {
                TranspileKotlinToLuaTask.writeMappingsYaml(File(outDir, "mappings.yaml"), allMappings)
            }
        }
    }
}
