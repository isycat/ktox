package com.isycat.ktox.js

import com.isycat.ktox.core.gradle.KtoxPluginSupport
import com.isycat.ktox.core.gradle.KtoxTranspileExtension
import com.isycat.ktox.js.engine.V8Engine
import com.isycat.ktox.js.gradle.TranspileKotlinToJsTask
import com.isycat.ktox.js.transpiler.JsFileTranspiler
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.SetProperty

/**
 * Gradle plugin that adds Kotlin-to-JavaScript transpilation support.
 *
 * Apply this plugin to a Kotlin project to automatically generate JavaScript output
 * from Kotlin source files. The [com.isycat.ktox.js.gradle.TranspileKotlinToJsTask] is registered
 * and wired to run as part of the `assemble` lifecycle task.
 *
 * When [KotlinToJsExtension.failOnKotlinErrors] is `true` (the default),
 * `transpileKotlinToJs` depends on `compileKotlin` so that the transpiler fails if there
 * are Kotlin compilation errors.
 *
 * Plugin id: `com.isycat.ktox.js`
 */
class KotlinToJsPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("kotlinToJs", KotlinToJsExtension::class.java)

        // Here, not in the transpile task's configuration action: a source root is part of the
        // project model, and a task nobody asked for never runs its configuration.
        KtoxPluginSupport.registerGeneratedSourceRoot(project)
        extension.outputDirectory.convention(project.layout.buildDirectory.dir("generated/js"))

        project.tasks.register("transpileKotlinToJs", TranspileKotlinToJsTask::class.java) { task ->
            KtoxPluginSupport.wireSourceDirectories(project, task, includeClassesOutput = true)
            task.outputDirectory.convention(extension.outputDirectory)
            task.skipImportPackages.convention(extension.skipImportPackages)
            task.rootNamespace.convention(extension.rootNamespace)
            task.includePackages.convention(extension.includePackages)
            task.copyKtoxLib.convention(false)
            task.treatAllAsLibrarySource.convention(false)
            task.failOnUnsupported.convention(extension.failOnUnsupported)
            task.useV8Target.convention(false)
            task.printlnFunctionName.convention("console.log")
            task.printFunctionName.convention("process.stdout.write")
            task.useOptionalChaining.convention(false)
            task.additionalCompanionLibs.convention(emptySet())
            task.description = "Transpiles Kotlin source files to JavaScript."
            task.group = "build"
            KtoxPluginSupport.wireWorkerClasspath(project, task, KotlinToJsPlugin::class.java)
        }

        val v8 = V8Engine.register(project)
        project.tasks.register("checkJsOutput", com.isycat.ktox.js.gradle.CheckJsOutputTask::class.java) { task ->
            task.jsDirectory.convention(extension.outputDirectory)
            task.engineDirectory.convention(v8.flatMap { it.engineDirectory })
            // This target emits ES modules.
            task.modules.convention(true)
            task.dependsOn("transpileKotlinToJs")
            task.description = "Syntax-checks every emitted .js file on the V8 Gradle supplies."
            task.group = "verification"
        }

        project.tasks.matching { it.name == "assemble" }.configureEach { assemble ->
            assemble.dependsOn("transpileKotlinToJs")
        }

        // Emitted-output syntax check rides the check lifecycle.
        project.tasks.matching { it.name == "check" }.configureEach { check ->
            check.dependsOn("checkJsOutput")
        }

        KtoxPluginSupport.wireKtoxLibraryResources(project, "transpileKotlinToJs")
        KtoxPluginSupport.wireFailOnKotlinErrors(project, extension.failOnKotlinErrors, "transpileKotlinToJs")
    }
}

/** Extension DSL exposed as `kotlinToJs { }` in the consumer build script. */
abstract class KotlinToJsExtension : KtoxTranspileExtension() {
    /**
     * Import FQN prefixes that should NOT generate an import statement.
     * Defaults to [com.isycat.ktox.js.transpiler.JsFileTranspiler.DEFAULT_SKIP_IMPORT_PACKAGES].
     */
    abstract val skipImportPackages: SetProperty<String>

    init {
        skipImportPackages.convention(JsFileTranspiler.DEFAULT_SKIP_IMPORT_PACKAGES)
    }
}
