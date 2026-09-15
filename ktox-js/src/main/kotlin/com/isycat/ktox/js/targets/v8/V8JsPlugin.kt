package com.isycat.ktox.js.targets.v8

import com.isycat.ktox.core.gradle.KtoxPluginSupport
import com.isycat.ktox.core.gradle.KtoxTranspileExtension
import com.isycat.ktox.js.engine.V8Engine
import com.isycat.ktox.js.gradle.TranspileKotlinToJsTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.SetProperty

/**
 * Gradle plugin that adds Kotlin-to-JavaScript transpilation targeting the V8 engine
 * used by inline-script UI embeddings.
 *
 * Apply this plugin to a Kotlin project to automatically generate inline JavaScript output
 * from Kotlin source files.  Unlike the base [com.isycat.ktox.js.KotlinToJsPlugin], the V8
 * variant sets `moduleSystem = None` by default (no `import`/`require` statements).
 *
 * Plugin id: `com.isycat.ktox.js.v8`
 */
class V8JsPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("kotlinToV8Js", KotlinToV8JsExtension::class.java)

        // Here, not in the transpile task's configuration action: a source root is part of the
        // project model, and a task nobody asked for never runs its configuration.
        KtoxPluginSupport.registerGeneratedSourceRoot(project)
        extension.outputDirectory.convention(project.layout.buildDirectory.dir("generated/js-v8"))

        project.tasks.register("transpileKotlinToV8Js", TranspileKotlinToJsTask::class.java) { task ->
            KtoxPluginSupport.wireSourceDirectories(project, task, includeClassesOutput = true)
            task.outputDirectory.convention(extension.outputDirectory)
            task.skipImportPackages.convention(extension.skipImportPackages)
            task.rootNamespace.convention(extension.rootNamespace)
            task.includePackages.convention(extension.includePackages)
            task.copyKtoxLib.convention(false)
            task.treatAllAsLibrarySource.convention(false)
            task.failOnUnsupported.convention(extension.failOnUnsupported)
            task.useV8Target.convention(true)
            task.printlnFunctionName.convention("console.log")
            task.printFunctionName.convention("process.stdout.write")
            task.useOptionalChaining.convention(false)
            task.additionalCompanionLibs.convention(emptySet())
            task.description = "Transpiles Kotlin source files to V8 JavaScript."
            task.group = "build"
            KtoxPluginSupport.wireWorkerClasspath(project, task, V8JsPlugin::class.java)
        }

        val v8 = V8Engine.register(project)
        project.tasks.register("checkJsOutput", com.isycat.ktox.js.gradle.CheckJsOutputTask::class.java) { task ->
            task.jsDirectory.convention(extension.outputDirectory)
            task.engineDirectory.convention(v8.flatMap { it.engineDirectory })
            // This target emits scripts: no import or export.
            task.modules.convention(false)
            task.dependsOn("transpileKotlinToV8Js")
            task.description = "Syntax-checks every emitted .js file on the V8 Gradle supplies."
            task.group = "verification"
        }

        project.tasks.matching { it.name == "assemble" }.configureEach { assemble ->
            assemble.dependsOn("transpileKotlinToV8Js")
        }

        // Emitted-output syntax check rides the check lifecycle.
        project.tasks.matching { it.name == "check" }.configureEach { check ->
            check.dependsOn("checkJsOutput")
        }

        KtoxPluginSupport.wireKtoxLibraryResources(project, "transpileKotlinToV8Js")
        KtoxPluginSupport.wireFailOnKotlinErrors(project, extension.failOnKotlinErrors, "transpileKotlinToV8Js")
    }
}

/** Extension DSL exposed as `kotlinToV8Js { }` in the consumer build script. */
abstract class KotlinToV8JsExtension : KtoxTranspileExtension() {
    /**
     * Import FQN prefixes that should NOT generate an import statement.
     * Defaults to an empty set.
     */
    abstract val skipImportPackages: SetProperty<String>

    init {
        skipImportPackages.convention(emptySet())
    }
}
