package com.isycat.ktox.cpp

import com.isycat.ktox.core.gradle.KtoxPluginSupport
import com.isycat.ktox.core.gradle.KtoxTranspileExtension
import com.isycat.ktox.cpp.gradle.CompileCppTask
import com.isycat.ktox.cpp.gradle.RunCppTask
import com.isycat.ktox.cpp.gradle.TranspileKotlinToCppTask
import com.isycat.ktox.cpp.transpiler.CppFileTranspiler
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

class KotlinToCppPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("kotlinToCpp", KotlinToCppExtension::class.java)

        // Here, not in the transpile task's configuration action: a source root is part of the
        // project model, and a task nobody asked for never runs its configuration.
        KtoxPluginSupport.registerGeneratedSourceRoot(project)

        extension.outputDirectory.convention(project.layout.buildDirectory.dir("generated/cpp"))
        val cppBinaryDir = project.layout.buildDirectory.dir("generated/cpp-binary")

        project.tasks.register("transpileKotlinToCpp", TranspileKotlinToCppTask::class.java) { task ->
            KtoxPluginSupport.wireSourceDirectories(project, task)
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

        project.tasks.register("checkCppOutput", com.isycat.ktox.cpp.gradle.CheckCppOutputTask::class.java) { task ->
            task.cppDirectory.convention(extension.outputDirectory)
            task.cppStandard.convention(extension.cppStandard)
            task.dependsOn("transpileKotlinToCpp")
            task.description = "Syntax-checks every emitted .hpp with -fsyntax-only (skips without g++/clang++)."
            task.group = "verification"
        }

        // Emitted-output syntax check rides the check lifecycle (best-effort: skips without a
        // compiler) - the same guarantee checkLuaOutput/checkJsOutput give the other targets.
        project.tasks.matching { it.name == "check" }.configureEach { check ->
            check.dependsOn("checkCppOutput")
        }

        KtoxPluginSupport.wireFailOnKotlinErrors(project, extension.failOnKotlinErrors, "transpileKotlinToCpp")

        project.afterEvaluate {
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

abstract class KotlinToCppExtension : KtoxTranspileExtension() {
    abstract val skipIncludePackages: SetProperty<String>
    abstract val copyKtoxLib: Property<Boolean>
    abstract val failOnCppErrors: Property<Boolean>
    abstract val mainFunction: Property<String>
    abstract val mainHeader: Property<String>
    abstract val cppStandard: Property<String>

    init {
        skipIncludePackages.convention(CppFileTranspiler.DEFAULT_SKIP_INCLUDE_PACKAGES)
        copyKtoxLib.convention(true)
        failOnCppErrors.convention(true)
        mainFunction.convention("")
        mainHeader.convention("Main.hpp")
        // The emitter TARGETS C++20: object literals lower to designated initialisers, which
        // c++17 only accepts as a GCC/clang extension — MSVC refuses them outright (C7555), so
        // the old c++17 default meant the emitted output could not compile on the one toolchain
        // family the discovery chain reaches on Windows.
        cppStandard.convention("c++20")
    }
}
