package com.isycat.ktox.js

import com.isycat.ktox.core.gradle.KtoxPluginSupport
import com.isycat.ktox.js.gradle.TranspileKotlinToJsTask
import com.isycat.ktox.js.transpiler.JsFileTranspiler
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.SourceSetContainer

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
        extension.outputDirectory.convention(project.layout.buildDirectory.dir("generated/js"))

        project.tasks.register("transpileKotlinToJs", TranspileKotlinToJsTask::class.java) { task ->
            val sourceSets = project.extensions.findByType(SourceSetContainer::class.java)
            if (sourceSets != null) {
                val mainSourceSet = sourceSets.findByName("main")
                if (mainSourceSet != null) {
                    // Use only Kotlin source directories (not allSource which includes resource
                    // directories) so that library-resources dirs added by other language plugins
                    // via wireKtoxLibraryResources are not picked up as implicit task inputs,
                    // avoiding Gradle's implicit task dependency violation.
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

        project.tasks.matching { it.name == "assemble" }.configureEach { assemble ->
            assemble.dependsOn("transpileKotlinToJs")
        }

        KtoxPluginSupport.wireKtoxLibraryResources(project, "transpileKotlinToJs")

        project.afterEvaluate {
            if (extension.failOnKotlinErrors.get()) {
                if (project.tasks.findByName("compileKotlin") != null) {
                    project.tasks.named("transpileKotlinToJs").configure { task ->
                        task.dependsOn("compileKotlin")
                    }
                }
            }
        }
    }
}

/** Extension DSL exposed as `kotlinToJs { }` in the consumer build script. */
abstract class KotlinToJsExtension {
    /**
     * Import FQN prefixes that should NOT generate an import statement.
     * Defaults to [com.isycat.ktox.js.transpiler.JsFileTranspiler.DEFAULT_SKIP_IMPORT_PACKAGES].
     */
    abstract val skipImportPackages: SetProperty<String>

    /**
     * Optional package prefix filter.  When non-empty only files whose declared
     * package starts with one of the listed prefixes are transpiled.
     * An empty list means "transpile everything."
     */
    abstract val includePackages: ListProperty<String>

    /**
     * Root package namespace for this project. When set, this prefix is stripped from
     * import paths and output file paths so generated JS is relative to the project root.
     *
     * Example: `rootNamespace.set("com.example.myapp")`
     */
    abstract val rootNamespace: Property<String>

    /**
     * When `true` (the default), `transpileKotlinToJs` is wired to depend on
     * `compileKotlin` so that the build fails fast when there are Kotlin compilation errors.
     *
     * Set to `false` to decouple the transpiler from Kotlin compilation.
     */
    abstract val failOnKotlinErrors: Property<Boolean>

    /**
     * When `true` (the default), any unsupported Kotlin construct encountered during
     * transpilation fails the build with a [com.isycat.ktox.core.KtoxUnsupportedException]
     * instead of emitting a `/* unsupported: … */` comment in the generated JS output.
     *
     * Set to `false` to restore the legacy behaviour:
     * ```kotlin
     * kotlinToJs {
     *     failOnUnsupported.set(false)
     * }
     * ```
     */
    abstract val failOnUnsupported: Property<Boolean>

    /**
     * Directory where generated `.js` files are written.
     * Defaults to `<buildDir>/generated/js`.
     *
     * Override to place JS output anywhere convenient:
     * ```kotlin
     * kotlinToJs {
     *     outputDirectory.set(layout.projectDirectory.dir("js"))
     * }
     * ```
     */
    abstract val outputDirectory: DirectoryProperty

    init {
        skipImportPackages.convention(JsFileTranspiler.DEFAULT_SKIP_IMPORT_PACKAGES)
        includePackages.convention(emptyList())
        rootNamespace.convention("")
        @Suppress("UNCHECKED_CAST")
        failOnKotlinErrors.convention(true)
        @Suppress("UNCHECKED_CAST")
        failOnUnsupported.convention(true)
    }
}
