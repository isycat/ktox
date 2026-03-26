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

    /**
     * Populates [KtoxTranspileTask.workerClasspath] so the classloader-isolated
     * transpile worker has access to both the ktox plugin JARs and
     * `kotlin-compiler-embeddable`.
     *
     * The plugin JAR files are obtained by inspecting the calling classloader
     * (via [pluginClass]) rather than declaring a Maven coordinate.
     *
     * KCE is resolved via a detached Gradle configuration so that it is not
     * added to the build classpath (which would re-trigger the KGP warning).
     */
    fun wireWorkerClasspath(
        project: Project,
        task: KtoxTranspileTask,
        pluginClass: Class<*>,
    ) {
        val pluginClasspathFiles = buildList {
            var cl: ClassLoader? = pluginClass.classLoader
            while (cl != null) {
                runCatching {
                    val method = cl!!.javaClass.getMethod("getURLs")
                    @Suppress("UNCHECKED_CAST")
                    val urls = method.invoke(cl) as? Array<java.net.URL> ?: emptyArray()
                    urls.mapNotNull { url ->
                        runCatching { java.io.File(url.toURI()) }.getOrNull()?.takeIf { it.exists() }
                    }.let { addAll(it) }
                }
                cl = cl!!.parent
            }
        }.distinct()

        val kceConfig = project.configurations.detachedConfiguration(
            project.dependencies.create("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10"),
        )

        task.workerClasspath.from(pluginClasspathFiles)
        task.workerClasspath.from(kceConfig)
    }
}
