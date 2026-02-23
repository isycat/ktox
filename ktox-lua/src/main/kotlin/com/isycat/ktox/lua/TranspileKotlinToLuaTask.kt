package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.FileTranspiler
import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * Gradle task that transpiles Kotlin `.kt` source files to Lua `.lua` files.
 *
 * Input source directories are discovered from the `main` source set by
 * [KotlinToLuaPlugin].  Output files are written under [outputDirectory],
 * mirroring the original package structure so that `foo/Bar.kt` becomes
 * `foo/Bar.lua`.
 */
abstract class TranspileKotlinToLuaTask : DefaultTask() {

    /** Source directories containing Kotlin files to transpile. */
    @get:InputFiles
    abstract val sourceDirectories: ConfigurableFileCollection

    /** Root directory where generated `.lua` files are written. */
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    /**
     * Optional package prefix filter. When non-empty only files whose declared
     * package starts with one of the listed prefixes are transpiled.
     */
    @get:Input
    abstract val includePackages: ListProperty<String>

    /**
     * Class lowering strategy — see [LuaClassMode] for available options.
     * Defaults to [LuaClassMode.LUA_METATABLE].
     */
    @get:Input
    abstract val classMode: Property<LuaClassMode>

    /**
     * Import FQN prefixes that should NOT generate a `require()` call in the
     * transpiled output.  Defaults to [FileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES].
     */
    @get:Input
    abstract val skipRequirePackages: SetProperty<String>

    /**
     * Root package namespace for this project. When non-empty, this prefix is
     * stripped from both `require()` paths and output file paths so that all
     * generated Lua is relative to the project root rather than the full
     * package hierarchy.
     *
     * Example: with `rootNamespace = "com.isycat.pocket"`,
     * `com.isycat.pocket.utils.UtilClass` becomes `utils/UtilClass.lua` and
     * its require path becomes `"utils/UtilClass"`.
     */
    @get:Input
    abstract val rootNamespace: Property<String>

    @TaskAction
    fun transpile() {
        val outDir = outputDirectory.get().asFile
        outDir.mkdirs()

        val transpiler = KotlinToLuaTranspiler()
        val packageFilter = includePackages.get()
        val mode = classMode.get()
        val skipPackages = skipRequirePackages.get()
        val rootPkg = rootNamespace.get()

        transpiler.use {
            sourceDirectories.asFileTree.matching { it.include("**/*.kt") }.forEach { ktFile ->
                try {
                    val pkg = transpiler.packageOf(ktFile)
                    if (packageFilter.isNotEmpty() && packageFilter.none { pkg.startsWith(it) }) {
                        return@forEach
                    }
                    val lua = transpiler.transpile(ktFile, mode, skipPackages, rootPkg)
                    if (lua.isNotBlank()) {
                        val relativePath = resolveRelativePath(ktFile, rootPkg)
                        val outFile = File(outDir, relativePath.removeSuffix(".kt") + ".lua")
                        outFile.parentFile?.mkdirs()
                        outFile.writeText(lua)
                        logger.info("Transpiled ${ktFile.name} -> ${outFile.relativeTo(outDir)}")
                    }
                } catch (e: Exception) {
                    logger.warn("Failed to transpile ${ktFile.absolutePath}: ${e.message}")
                }
            }
        }
    }

    private fun resolveRelativePath(file: File, rootNamespace: String = ""): String {
        for (srcDir in sourceDirectories.files) {
            if (file.startsWith(srcDir)) {
                val relative = file.relativeTo(srcDir).path
                if (rootNamespace.isNotEmpty()) {
                    val prefix = rootNamespace.replace('.', '/') + "/"
                    if (relative.startsWith(prefix)) {
                        return relative.removePrefix(prefix)
                    }
                }
                return relative
            }
        }
        return file.name
    }
}
