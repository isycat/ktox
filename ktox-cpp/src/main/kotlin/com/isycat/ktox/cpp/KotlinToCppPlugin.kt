package com.isycat.ktox.cpp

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

        project.tasks.register("transpileKotlinToCpp", TranspileKotlinToCppTask::class.java) { task ->
            val sourceSets = project.extensions.findByType(SourceSetContainer::class.java)
            if (sourceSets != null) {
                val mainSourceSet = sourceSets.findByName("main")
                if (mainSourceSet != null) {
                    task.sourceDirectories.from(mainSourceSet.allSource.srcDirs)
                }
            }
            task.outputDirectory.convention(extension.outputDirectory)
            task.includePackages.convention(extension.includePackages)
            task.skipIncludePackages.convention(extension.skipIncludePackages)
            task.rootNamespace.convention(extension.rootNamespace)
            task.copyKtoxLib.convention(extension.copyKtoxLib)
            task.description = "Transpiles Kotlin source files to C++."
            task.group = "build"
        }

        project.tasks.matching { it.name == "assemble" }.configureEach { assemble ->
            assemble.dependsOn("transpileKotlinToCpp")
        }

        project.afterEvaluate {
            if (extension.failOnKotlinErrors.get()) {
                if (project.tasks.findByName("compileKotlin") != null) {
                    project.tasks.named("transpileKotlinToCpp").configure { task ->
                        task.dependsOn("compileKotlin")
                    }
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
    abstract val outputDirectory: DirectoryProperty

    init {
        includePackages.convention(emptyList())
        skipIncludePackages.convention(CppFileTranspiler.DEFAULT_SKIP_INCLUDE_PACKAGES)
        rootNamespace.convention("")
        copyKtoxLib.convention(true)
        failOnKotlinErrors.convention(true)
    }
}
