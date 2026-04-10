package com.isycat.ktox.cpp

import com.isycat.ktox.core.gradle.KtoxPluginSupport
import com.isycat.ktox.cpp.gradle.CompileCppTask
import com.isycat.ktox.cpp.gradle.RunCppTask
import com.isycat.ktox.cpp.gradle.TranspileKotlinToCppTask
import com.isycat.ktox.cpp.transpiler.CppFileTranspiler
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.SourceSetContainer

class KotlinToCppPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("kotlinToCpp", KotlinToCppExtension::class.java)

        extension.outputDirectory.convention(project.layout.buildDirectory.dir("generated/cpp"))
        val cppBinaryDir = project.layout.buildDirectory.dir("generated/cpp-binary")

        project.tasks.register("transpileKotlinToCpp", TranspileKotlinToCppTask::class.java) { task ->
            val sourceSets = project.extensions.findByType(SourceSetContainer::class.java)
            if (sourceSets != null) {
                val mainSourceSet = sourceSets.findByName("main")
                if (mainSourceSet != null) {
                    val kotlinSrcDirs =
                        (mainSourceSet.extensions.findByName("kotlin") as? org.gradle.api.file.SourceDirectorySet)
                            ?.srcDirs
                    task.sourceDirectories.from(kotlinSrcDirs ?: mainSourceSet.allSource.srcDirs)
                    task.classpath.from(mainSourceSet.compileClasspath)
                }
            }
            task.outputDirectory.convention(extension.outputDirectory)
            task.includePackages.convention(extension.includePackages)
            task.skipIncludePackages.convention(extension.skipIncludePackages)
            task.rootNamespace.convention(extension.rootNamespace)
            task.copyKtoxLib.convention(extension.copyKtoxLib)
            task.treatAllAsLibrarySource.convention(false)
            task.failOnUnsupported.convention(extension.failOnUnsupported)
            task.description = "Transpiles Kotlin source files to C++."
            task.group = "build"
            KtoxPluginSupport.wireWorkerClasspath(project, task, KotlinToCppPlugin::class.java)
        }

        project.tasks.register("compileCpp", CompileCppTask::class.java) { task ->
            task.inputDirectory.convention(extension.outputDirectory)
            task.outputDirectory.convention(cppBinaryDir)
            task.mainFunction.convention(extension.mainFunction)
            task.mainHeader.convention(extension.mainHeader)
            task.cppStandard.convention(extension.cppStandard)
            task.failOnCppErrors.convention(extension.failOnCppErrors)
            task.dependsOn("transpileKotlinToCpp")
            task.description = "Compiles the transpiled C++ output."
            task.group = "build"
        }

        project.tasks.register("runCpp", RunCppTask::class.java) { task ->
            task.binaryDirectory.convention(cppBinaryDir)
            task.description = "Runs the compiled C++ binary."
            task.group = "build"
        }

        project.tasks.matching { it.name == "assemble" }.configureEach { assemble ->
            assemble.dependsOn("transpileKotlinToCpp")
        }

        KtoxPluginSupport.wireKtoxLibraryResources(project, "transpileKotlinToCpp")

        // TODO: when a runCppTests task is added, wire it into check and test
        //   identically to how the Lua plugin wires runLuaTests:
        //     project.tasks.matching { it.name == "check" }.configureEach { it.dependsOn("runCppTests") }
        //     project.tasks.matching { it.name == "test" }.configureEach { it.dependsOn("runCppTests") }

        project.afterEvaluate {
            if (extension.failOnKotlinErrors.get()) {
                if (project.tasks.findByName("compileKotlin") != null) {
                    project.tasks.named("transpileKotlinToCpp").configure { task ->
                        task.dependsOn("compileKotlin")
                    }
                }
            }
            // Only wire runCpp into the compileCpp dependency chain when an entry point is
            // configured. This way `./gradlew runCpp` without a mainFunction just emits a
            // warning rather than triggering a full compilation attempt.
            val mainFn = extension.mainFunction.orNull?.takeIf { it.isNotBlank() }
            if (mainFn != null) {
                project.tasks.named("runCpp").configure { task ->
                    task.dependsOn("compileCpp")
                }
            }
        }
    }
}

abstract class KotlinToCppExtension {
    abstract val includePackages: ListProperty<String>
    abstract val skipIncludePackages: SetProperty<String>
    abstract val rootNamespace: Property<String>
    abstract val copyKtoxLib: Property<Boolean>
    abstract val failOnKotlinErrors: Property<Boolean>
    abstract val failOnCppErrors: Property<Boolean>
    /**
     * When `true` (the default), any unsupported Kotlin construct encountered during
     * transpilation fails the build with a [com.isycat.ktox.core.KtoxUnsupportedException]
     * instead of emitting a `/* unsupported: … */` comment in the generated C++ output.
     *
     * Set to `false` to restore the legacy behaviour:
     * ```kotlin
     * kotlinToCpp {
     *     failOnUnsupported.set(false)
     * }
     * ```
     */
    abstract val failOnUnsupported: Property<Boolean>
    abstract val outputDirectory: DirectoryProperty
    abstract val mainFunction: Property<String>
    abstract val mainHeader: Property<String>
    abstract val cppStandard: Property<String>

    init {
        includePackages.convention(emptyList())
        skipIncludePackages.convention(CppFileTranspiler.DEFAULT_SKIP_INCLUDE_PACKAGES)
        rootNamespace.convention("")
        copyKtoxLib.convention(true)
        failOnKotlinErrors.convention(true)
        failOnCppErrors.convention(true)
        failOnUnsupported.convention(true)
        mainFunction.convention("")
        mainHeader.convention("Main.hpp")
        cppStandard.convention("c++17")
    }
}
