package com.isycat.ktox.js.targets.v8

import com.isycat.ktox.core.gradle.KtoxPluginSupport
import com.isycat.ktox.js.gradle.TranspileKotlinToJsTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.SourceSetContainer

/**
 * Gradle plugin that adds Kotlin-to-JavaScript transpilation targeting the V8 engine
 * used by Dota 2's Panorama UI system.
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
        extension.outputDirectory.convention(project.layout.buildDirectory.dir("generated/js-v8"))

        project.tasks.register("transpileKotlinToV8Js", TranspileKotlinToJsTask::class.java) { task ->
            val sourceSets = project.extensions.findByType(SourceSetContainer::class.java)
            if (sourceSets != null) {
                val mainSourceSet = sourceSets.findByName("main")
                if (mainSourceSet != null) {
                    val kotlinSrcDirs =
                        (mainSourceSet.extensions.findByName("kotlin") as? org.gradle.api.file.SourceDirectorySet)
                            ?.srcDirs
                    task.sourceDirectories.from(kotlinSrcDirs ?: mainSourceSet.allSource.srcDirs)
                    // Include the project's own compiled classes so transpilation can
                    // load/instantiate project types (e.g. annotation-driven views) at
                    // transpile time without extra consumer build-script wiring.
                    task.classpath.from(mainSourceSet.output.classesDirs)
                    task.classpath.from(mainSourceSet.compileClasspath)
                }
            }
            task.outputDirectory.convention(extension.outputDirectory)
            task.skipImportPackages.convention(extension.skipImportPackages)
            task.rootNamespace.convention(extension.rootNamespace)
            task.includePackages.convention(emptyList())
            task.copyKtoxLib.convention(false)
            task.treatAllAsLibrarySource.convention(false)
            task.failOnUnsupported.convention(extension.failOnUnsupported)
            task.useV8Target.convention(true)
            task.printlnFunctionName.convention("console.log")
            task.printFunctionName.convention("process.stdout.write")
            task.useOptionalChaining.convention(false)
            task.additionalCompanionLibs.convention(emptySet())
            task.description = "Transpiles Kotlin source files to V8/Panorama JavaScript."
            task.group = "build"
            KtoxPluginSupport.wireWorkerClasspath(project, task, V8JsPlugin::class.java)
        }

        project.tasks.matching { it.name == "assemble" }.configureEach { assemble ->
            assemble.dependsOn("transpileKotlinToV8Js")
        }

        KtoxPluginSupport.wireKtoxLibraryResources(project, "transpileKotlinToV8Js")

        project.afterEvaluate {
            if (extension.failOnKotlinErrors.get()) {
                if (project.tasks.findByName("compileKotlin") != null) {
                    project.tasks.named("transpileKotlinToV8Js").configure { task ->
                        task.dependsOn("compileKotlin")
                    }
                }
            }
        }
    }
}

/** Extension DSL exposed as `kotlinToV8Js { }` in the consumer build script. */
abstract class KotlinToV8JsExtension {
    /**
     * Import FQN prefixes that should NOT generate an import statement.
     * Defaults to an empty set.
     */
    abstract val skipImportPackages: SetProperty<String>

    /**
     * Root package namespace for this project. When set, this prefix is stripped from
     * output file paths so generated JS is relative to the project root.
     */
    abstract val rootNamespace: Property<String>

    /**
     * When `true` (the default), `transpileKotlinToV8Js` is wired to depend on
     * `compileKotlin` so that the build fails fast on Kotlin compilation errors.
     */
    abstract val failOnKotlinErrors: Property<Boolean>

    /**
     * Directory where generated `.js` files are written.
     * Defaults to `<buildDir>/generated/js-v8`.
     */
    abstract val outputDirectory: DirectoryProperty

    /**
     * When `true` (the default), any unsupported Kotlin construct encountered during
     * transpilation fails the build with a [com.isycat.ktox.core.KtoxUnsupportedException]
     * instead of emitting a `/* unsupported: … */` comment in the generated JS output.
     *
     * Set to `false` to restore the legacy behaviour:
     * ```kotlin
     * kotlinToV8Js {
     *     failOnUnsupported.set(false)
     * }
     * ```
     */
    abstract val failOnUnsupported: Property<Boolean>

    init {
        skipImportPackages.convention(emptySet())
        rootNamespace.convention("")
        @Suppress("UNCHECKED_CAST")
        failOnKotlinErrors.convention(true)
        @Suppress("UNCHECKED_CAST")
        failOnUnsupported.convention(true)
    }
}
