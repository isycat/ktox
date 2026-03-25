package com.isycat.ktox.core.gradle

import org.gradle.api.Project
import org.gradle.api.tasks.SourceSetContainer

/**
 * Shared wiring utilities for ktox language plugins.
 *
 * Provides [wireKtoxLibraryResources] so every language plugin can register the
 * auto-generated library descriptor directory into the JAR and wire task
 * ordering with a single call.
 */
object KtoxPluginSupport {

    /**
     * Wires the [KtoxTranspileTask.libraryResourcesDirectory] of [transpileTaskName]
     * into the main source set's resources so the generated library descriptor and
     * bundled target-language files are included in the published JAR automatically.
     *
     * Also sets the default convention for [KtoxTranspileTask.libraryResourcesDirectory]
     * and makes `processResources` / `sourcesJar` depend on [transpileTaskName].
     *
     * **One call is all a language plugin needs for full library-source support:**
     * ```kotlin
     * KtoxPluginSupport.wireKtoxLibraryResources(project, "transpileKotlinToLua")
     * ```
     */
    fun wireKtoxLibraryResources(project: Project, transpileTaskName: String) {
        // Set the default convention for libraryResourcesDirectory based on languageType.
        project.tasks.withType(KtoxTranspileTask::class.java).named(transpileTaskName) { task ->
            task.libraryResourcesDirectory.convention(
                project.layout.buildDirectory.dir(
                    "generated/${task.languageType.id}-library-resources",
                ),
            )
        }

        project.afterEvaluate {
            val sourceSets = project.extensions.findByType(SourceSetContainer::class.java)
            if (sourceSets != null) {
                val mainSourceSet = sourceSets.findByName("main")
                if (mainSourceSet != null) {
                    val libResDir = project.tasks
                        .withType(KtoxTranspileTask::class.java)
                        .named(transpileTaskName)
                        .flatMap { it.libraryResourcesDirectory }
                    mainSourceSet.resources.srcDir(libResDir)
                }
            }
            project.tasks.matching { it.name == "processResources" }.configureEach { task ->
                task.dependsOn(transpileTaskName)
            }
            project.tasks.matching { it.name == "sourcesJar" }.configureEach { task ->
                task.dependsOn(transpileTaskName)
            }
        }
    }
}
