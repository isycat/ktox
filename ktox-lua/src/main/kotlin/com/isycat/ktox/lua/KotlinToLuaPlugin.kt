package com.isycat.ktox.lua

import com.isycat.ktox.core.gradle.KtoxPluginSupport
import com.isycat.ktox.core.gradle.KtoxTranspileExtension
import com.isycat.ktox.lua.gradle.CheckLuaOutputTask
import com.isycat.ktox.lua.gradle.RunLuaTask
import com.isycat.ktox.lua.gradle.RunLuaTestsTask
import com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask
import com.isycat.ktox.lua.transpiler.LuaFileTranspiler
import com.isycat.ktox.lua.transpiler.LuaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.SourceSetContainer

/**
 * Gradle plugin that adds Kotlin-to-Lua transpilation support.
 *
 * Apply this plugin to a Kotlin project to automatically generate Lua output
 * from Kotlin source files. The [com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask] is registered and
 * wired to run as part of the `assemble` lifecycle task.
 *
 * When [KotlinToLuaExtension.failOnKotlinErrors] is `true` (the default),
 * `transpileKotlinToLua` depends on `compileKotlin` so that the transpiler
 * fails if there are Kotlin compilation errors.
 *
 * Plugin id: `com.isycat.ktox.lua`
 */
class KotlinToLuaPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("kotlinToLua", KotlinToLuaExtension::class.java)

        // Here, not in the transpile task's configuration action: a source root is part of the
        // project model, and a task nobody asked for never runs its configuration.
        KtoxPluginSupport.registerGeneratedSourceRoot(project)

        // Default output directory; overridable via `kotlinToLua { outputDirectory.set(...) }`.
        extension.outputDirectory.convention(project.layout.buildDirectory.dir("generated/lua"))

        // Default Lua test directory.
        extension.luaTestDirectory.convention(project.layout.projectDirectory.dir("src/test/lua"))

        // Default to Lua 5.1 (LuaJIT-safe bitwise via the `bit` library).
        extension.luaVersion.convention(LuaVersion.LUA_5_1)

        project.tasks.register("transpileKotlinToLua", TranspileKotlinToLuaTask::class.java) { task ->
            KtoxPluginSupport.wireSourceDirectories(project, task)
            task.outputDirectory.convention(extension.outputDirectory)
            task.includePackages.convention(extension.includePackages)
            task.skipRequirePackages.convention(extension.skipRequirePackages)
            task.rootNamespace.convention(extension.rootNamespace)
            task.copyKtoxLib.convention(extension.copyKtoxLib)
            task.treatAllAsLibrarySource.convention(false)
            task.failOnUnsupported.convention(extension.failOnUnsupported)
            task.writeMappingsYaml.convention(extension.writeMappingsYaml)
            task.emitLuaLsAnnotations.convention(extension.emitLuaLsAnnotations)
            task.excludeFileAnnotations.convention(extension.excludeFileAnnotations)
            task.luaVersion.convention(extension.luaVersion)
            task.description = "Transpiles Kotlin source files to Lua."
            task.group = "build"
            KtoxPluginSupport.wireWorkerClasspath(project, task, KotlinToLuaPlugin::class.java)
            // ── Benchmark timing ──────────────────────────────────────────────────────
            var startMs = 0L
            task.doFirst { startMs = System.currentTimeMillis() }
            task.doLast { t ->
                t.logger.lifecycle(
                    "[ktox benchmark] transpileKotlinToLua: ${System.currentTimeMillis() - startMs}ms",
                )
            }
        }

        project.tasks.register("runLua", RunLuaTask::class.java) { task ->
            task.luaDirectory.convention(extension.outputDirectory)
            task.luaEntryPoint.convention(extension.luaEntryPoint)
            task.dependsOn("transpileKotlinToLua")
            task.description = "Runs the transpiled Lua entry point using the bundled LuaJ interpreter."
            task.group = "build"
        }

        project.tasks.register("checkLuaOutput", CheckLuaOutputTask::class.java) { task ->
            task.luaDirectory.convention(extension.outputDirectory)
            task.dependsOn("transpileKotlinToLua")
            task.description = "Compile-checks every emitted .lua file (load only, nothing executes)."
            task.group = "verification"
        }

        project.tasks.register("runLuaTests", RunLuaTestsTask::class.java) { task ->
            task.luaDirectory.convention(extension.outputDirectory)
            task.luaTestDirectory.convention(extension.luaTestDirectory)
            task.resultsDirectory.convention(project.layout.buildDirectory.dir("test-results/runLuaTests"))
            task.binaryResultsDirectory.convention(
                project.layout.buildDirectory.dir("test-results/runLuaTests/binary"),
            )
            task.htmlReportsDirectory.convention(
                project.layout.buildDirectory.dir("reports/tests/runLuaTests"),
            )
            task.dependsOn("transpileKotlinToLua")
            task.description =
                "Runs Lua test files found in the lua test directory using the bundled LuaJ interpreter."
            task.group = "verification"
        }

        // Wire transpileKotlinToLua into the assemble lifecycle so that
        // `./gradlew build` always produces up-to-date Lua output.
        project.tasks.matching { it.name == "assemble" }.configureEach { assemble ->
            assemble.dependsOn("transpileKotlinToLua")
        }

        // Wire runLuaTests + the emitted-output compile check into the check lifecycle so that
        // `./gradlew build` (which runs check) validates the Lua output as well as the test suite.
        project.tasks.matching { it.name == "check" }.configureEach { check ->
            check.dependsOn("runLuaTests")
            check.dependsOn("checkLuaOutput")
        }

        // Wire runLuaTests into the test lifecycle so that `./gradlew test`
        // (and IntelliJ's "Run Tests" action, which targets the `test` task)
        // also executes Lua tests and emits per-test events to the Tooling API.
        project.tasks.matching { it.name == "test" }.configureEach { test ->
            test.dependsOn("runLuaTests")
        }

        // Wire the auto-generated library resources directory into the JAR and task
        // ordering — one call replaces all manual processResources/sourcesJar wiring.
        KtoxPluginSupport.wireKtoxLibraryResources(project, "transpileKotlinToLua")

        // When failOnKotlinErrors is true (default), make transpileKotlinToLua
        // depend on compileKotlin so that the transpiler task is skipped (and
        // the build fails) when there are Kotlin compilation errors.
        KtoxPluginSupport.wireFailOnKotlinErrors(project, extension.failOnKotlinErrors, "transpileKotlinToLua")

        project.afterEvaluate {
            // Register luaTestDirectory as a test source directory so that IDEs
            // (like IntelliJ) pick it up automatically.
            val sourceSets = project.extensions.findByType(SourceSetContainer::class.java)
            if (sourceSets != null) {
                val testSourceSet = sourceSets.findByName("test")
                if (testSourceSet != null) {
                    testSourceSet.resources.srcDir(extension.luaTestDirectory)
                }
            }
        }

        // Also add it to the 'idea' plugin if it's applied, though SourceSet
        // is usually enough for modern IntelliJ via Gradle.
        project.plugins.withId("idea") {
            project.extensions.configure(org.gradle.plugins.ide.idea.model.IdeaModel::class.java) { idea ->
                idea.module.testSources.from(extension.luaTestDirectory)
            }
        }
    }
}

/** Extension DSL exposed as `kotlinToLua { }` in the consumer build script. */
abstract class KotlinToLuaExtension : KtoxTranspileExtension() {
    /**
     * Import FQN prefixes that should NOT generate a `require()` call.
     * Defaults to [com.isycat.ktox.lua.transpiler.LuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES].
     */
    abstract val skipRequirePackages: SetProperty<String>

    /**
     * Target Lua language version, which selects how integer bitwise operators are emitted.
     * Defaults to [LuaVersion.LUA_5_1] (the `bit` library form that loads under LuaJIT and
     * LuaBitOp). Set to [LuaVersion.LUA_5_3] only when targeting a true Lua 5.3+ runtime, where
     * native `&`/`|`/`~`/`<<`/`>>` operators are used instead:
     * ```kotlin
     * kotlinToLua { luaVersion = LuaVersion.LUA_5_3 }
     * ```
     */
    abstract val luaVersion: Property<LuaVersion>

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
     * Directory containing Lua test files (`.lua`) executed by `runLuaTests`.
     * Defaults to `src/test/lua` relative to the project directory.
     *
     * If the directory does not exist the `runLuaTests` task is skipped
     * silently.  Override to use a different location:
     * ```kotlin
     * kotlinToLua {
     *     luaTestDirectory = layout.projectDirectory.dir("test/lua")
     * }
     * ```
     */
    abstract val luaTestDirectory: DirectoryProperty

    /**
     * When `true`, a `mappings.yaml` source-map file is written to
     * [outputDirectory] after transpilation.  Defaults to `false`.
     *
     * Enable for offline debugging tools that need a human-readable
     * Lua→Kotlin line-mapping file:
     * ```kotlin
     * kotlinToLua {
     *     writeMappingsYaml.set(true)
     * }
     * ```
     */
    abstract val writeMappingsYaml: Property<Boolean>

    /**
     * When `true` (the default), LuaLS type annotation comments (`---@class`,
     * `---@field`, `---@param`, `---@return`, `---@alias`) are emitted in the
     * generated Lua output to enable IDE type-checking via the Lua Language Server
     * (https://luals.github.io/).
     *
     * Can be overridden on the command line via the system property
     * `-Dktox.lua.emitLuaLsAnnotations=false` (e.g. for CI environments where
     * the annotations are not consumed).
     *
     * ```kotlin
     * kotlinToLua {
     *     emitLuaLsAnnotations.set(false)
     * }
     * ```
     */
    abstract val emitLuaLsAnnotations: Property<Boolean>

    /**
     * SIMPLE names of file-level annotations (`@file:X`) whose files are EXCLUDED from
     * transpilation: such files declare build-time DATA a consumer's own tooling reads from the
     * compiled classes, not runtime code. Empty by default; consumer plugins add their markers.
     */
    abstract val excludeFileAnnotations: SetProperty<String>

    init {
        skipRequirePackages.convention(LuaFileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES)
        excludeFileAnnotations.convention(emptySet())
        luaEntryPoint.convention("")
        @Suppress("UNCHECKED_CAST")
        copyKtoxLib.convention(true)
        @Suppress("UNCHECKED_CAST")
        writeMappingsYaml.convention(false)
        @Suppress("UNCHECKED_CAST")
        emitLuaLsAnnotations.convention(true)
    }
}
