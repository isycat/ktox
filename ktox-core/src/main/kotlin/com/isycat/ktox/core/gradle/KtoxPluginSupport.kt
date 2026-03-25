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
        // In afterEvaluate: force-configure the transpile task to (a) set the default
        // convention for libraryResourcesDirectory and (b) add that directory to the
        // main source set's resources.  Both actions are placed inside the same
        // .configure{} call so that:
        //   1. The task's own registration action runs first — at that moment
        //      mainSourceSet.resources does NOT yet include the library resources
        //      directory, so any eager srcDirs evaluation in the registration action
        //      cannot create a circular lazy-provider dependency.
        //   2. This configure action runs immediately after, setting the convention
        //      (so libraryResourcesDirectory.get() is safe from here on) and then
        //      adding the directory to resources.
        project.afterEvaluate {
            val sourceSets = project.extensions.findByType(SourceSetContainer::class.java)
            val mainSourceSet = sourceSets?.findByName("main")

            project.tasks.withType(KtoxTranspileTask::class.java)
                .named(transpileTaskName)
                .configure { task ->
                    task.libraryResourcesDirectory.convention(
                        project.layout.buildDirectory.dir(
                            "generated/${task.languageType.id}-library-resources",
                        ),
                    )
                    mainSourceSet?.resources?.srcDir(task.libraryResourcesDirectory)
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
