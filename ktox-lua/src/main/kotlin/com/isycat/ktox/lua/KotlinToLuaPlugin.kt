package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.FileTranspiler
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.SourceSetContainer

/**
 * Gradle plugin that adds Kotlin-to-Lua transpilation support.
 *
 * Apply this plugin to a Kotlin project to automatically generate Lua output
 * from Kotlin source files. The [TranspileKotlinToLuaTask] is registered and
 * wired to run after the `compileKotlin` task when Kotlin sources are present.
 *
 * Plugin id: `com.isycat.ktox.lua`
 */
class KotlinToLuaPlugin : Plugin<Project> {

    override fun apply(project: Project) {
        val extension = project.extensions.create("kotlinToLua", KotlinToLuaExtension::class.java)

        // Default output directory; overridable via `kotlinToLua { outputDirectory.set(...) }`.
        extension.outputDirectory.convention(project.layout.buildDirectory.dir("generated/lua"))

        project.tasks.register("transpileKotlinToLua", TranspileKotlinToLuaTask::class.java) { task ->
            val sourceSets = project.extensions.findByType(SourceSetContainer::class.java)
            if (sourceSets != null) {
                val mainSourceSet = sourceSets.findByName("main")
                if (mainSourceSet != null) {
                    task.sourceDirectories.from(mainSourceSet.allSource.srcDirs)
                }
            }
            task.outputDirectory.convention(extension.outputDirectory)
            task.includePackages.convention(extension.includePackages)
            task.classMode.convention(extension.defaultClassMode)
            task.skipRequirePackages.convention(extension.skipRequirePackages)
            task.rootNamespace.convention(extension.rootNamespace)
            task.copyKtoxLib.convention(extension.copyKtoxLib)
            task.description = "Transpiles Kotlin source files to Lua."
            task.group = "build"
        }

        project.tasks.register("runLua", RunLuaTask::class.java) { task ->
            task.luaDirectory.convention(extension.outputDirectory)
            task.luaEntryPoint.convention(extension.luaEntryPoint)
            task.dependsOn("transpileKotlinToLua")
            task.description = "Runs the transpiled Lua entry point using the bundled LuaJ interpreter."
            task.group = "build"
        }

        project.tasks.matching { it.name == "compileKotlin" }.configureEach { compileKotlin ->
            compileKotlin.finalizedBy("transpileKotlinToLua")
        }
    }
}

/** Extension DSL exposed as `kotlinToLua { }` in the consumer build script. */
abstract class KotlinToLuaExtension {
    /** Optional list of package prefixes to include; empty means include all. */
    abstract val includePackages: ListProperty<String>

    /**
     * Class lowering strategy used when transpiling Kotlin classes to Lua.
     * Defaults to [LuaClassMode.LUA_METATABLE].
     */
    abstract val defaultClassMode: Property<LuaClassMode>

    /**
     * Import FQN prefixes that should NOT generate a `require()` call.
     * Defaults to [FileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES].
     */
    abstract val skipRequirePackages: SetProperty<String>

    /**
     * Root package namespace for this project. When set, this prefix is
     * stripped from `require()` paths and output file paths so generated Lua
     * is relative to the project root rather than the full package hierarchy.
     *
     * Example: `rootNamespace.set("com.isycat.pocket")`
     */
    abstract val rootNamespace: Property<String>

    /**
     * When `true` (the default), the `ktox-lib.lua` runtime support file is
     * copied into [outputDirectory] alongside the transpiled Lua files so that
     * `require("ktox-lib")` resolves at runtime.
     *
     * Set to `false` if you supply your own `ktox-lib.lua`, bundle it through a
     * different mechanism, or simply do not need the runtime helpers.
     */
    abstract val copyKtoxLib: Property<Boolean>

    /**
     * Entry-point Lua file (relative to [outputDirectory]) that the `runLua`
     * task will execute.
     *
     * Example: `luaEntryPoint.set("Main.lua")`
     */
    abstract val luaEntryPoint: Property<String>

    /**
     * Directory where generated `.lua` files are written and where `runLua`
     * executes scripts from.  Defaults to `<buildDir>/generated/lua`.
     *
     * Override to place Lua output anywhere convenient:
     * ```kotlin
     * kotlinToLua {
     *     outputDirectory.set(layout.projectDirectory.dir("lua"))
     * }
     * ```
     */
    abstract val outputDirectory: DirectoryProperty

    init {
        includePackages.convention(emptyList())
        @Suppress("UNCHECKED_CAST")
        (defaultClassMode as Property<LuaClassMode>).convention(LuaClassMode.LUA_METATABLE)
        skipRequirePackages.convention(FileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES)
        rootNamespace.convention("")
        luaEntryPoint.convention("")
        @Suppress("UNCHECKED_CAST")
        (copyKtoxLib as Property<Boolean>).convention(true)
    }
}
