package com.isycat.ktox.core.gradle

import org.gradle.api.Project
import org.gradle.api.tasks.SourceSetContainer

/**
 * Shared wiring utilities for ktox language plugins.
 *
 * ## Overview of the Worker API pattern
 *
 * ktox uses Gradle's [org.gradle.workers.WorkerExecutor] with
 * [org.gradle.workers.ClassLoaderWorkerSpec.classpath] isolation to keep
 * `kotlin-compiler-embeddable` (KCE) off the plugin's own build classpath.
 *
 * **Why does KCE need to be off the build classpath?**
 * When the Kotlin Gradle Plugin (KGP) detects KCE on the same classpath it
 * emits a "duplicate artifact" warning and may behave unpredictably because
 * two competing copies of the Kotlin compiler end up in the same classloader.
 *
 * **Why `compileOnly` alone doesn't work in composite builds:**
 * In a Gradle composite build (`settings.gradle.kts { includeBuild("..") }`)
 * each included build's plugins run in an *isolated* classloader that is a
 * *sibling* of — not a child of — the consuming build's classloader.  KGP's
 * bundled copy of KCE is therefore invisible to the ktox classloader, so PSI
 * classes (`KtPsiFactory`, `Disposer`, …) are missing at runtime, causing
 * `NoClassDefFoundError`.
 *
 * **The correct fix:**
 * All PSI-based transpilation is submitted to a
 * [org.gradle.workers.WorkerExecutor.classLoaderIsolation] worker.  The worker
 * classpath is assembled at plugin-apply time (see [wireWorkerClasspath]) and
 * contains both the ktox plugin JARs and KCE.  The plugin's own build classpath
 * never sees KCE, so KGP's warning is gone; the worker's isolated classloader
 * does see KCE, so PSI works correctly at task-execution time.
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
     *
     * ### Placement inside `afterEvaluate`
     * Both actions (setting the convention and adding the srcDir) are deferred to
     * `afterEvaluate` so that:
     * 1. The task's own registration action runs first — at that moment
     *    `mainSourceSet.resources` does NOT yet include the library resources
     *    directory, so any eager `srcDirs` evaluation in the registration action
     *    cannot create a circular lazy-provider dependency.
     * 2. This configure action runs immediately after, making
     *    `libraryResourcesDirectory.get()` safe and adding the directory to the
     *    resource set.
     */
    fun wireKtoxLibraryResources(
        project: Project,
        transpileTaskName: String,
    ) {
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

            project.tasks
                .withType(KtoxTranspileTask::class.java)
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
     * `kotlin-compiler-embeddable` at task-execution time.
     *
     * ### Why classloader reflection?
     * At plugin-apply time the Gradle plugin classloader is an `URLClassLoader`
     * (or a subclass of it) whose `getURLs()` method exposes every JAR that was
     * placed on the plugin classpath.  Walking the parent chain and collecting
     * those URLs gives us the full transitive set of plugin JARs without having
     * to hard-code Maven coordinates.  `runCatching` is used at each level
     * because not every ClassLoader in the chain is an URLClassLoader (e.g. the
     * bootstrap classloader has no `getURLs()` method).
     *
     * ### Why a detached configuration for KCE?
     * A detached configuration is a fresh, lightweight Gradle dependency-resolution
     * context that is **not** added to any compile or runtime configuration.  This
     * means the resolved KCE JARs **never appear on the build classpath** and KGP's
     * duplicate-artifact check never fires.
     *
     * The detached configuration also participates in composite-build substitution
     * rules (`includeBuild`), so the correct version of KCE is resolved even when
     * the consuming project overrides the Kotlin version.
     *
     * @param project     The Gradle project whose dependency-resolution is used.
     * @param task        The transpile task whose [KtoxTranspileTask.workerClasspath]
     *                    is populated.
     * @param pluginClass Any class from the language plugin module; used solely to
     *                    obtain the correct [ClassLoader] for JAR discovery.
     */
    fun wireWorkerClasspath(
        project: Project,
        task: KtoxTranspileTask,
        pluginClass: Class<*>,
    ) {
        // Walk the classloader hierarchy of the plugin class, collecting every
        // JAR file exposed by URLClassLoader.getURLs().  Non-URLClassLoaders (e.g.
        // the JVM bootstrap loader) simply don't have that method — runCatching
        // swallows the NoSuchMethodException for those levels.
        val pluginClasspathFiles =
            buildList {
                var cl: ClassLoader? = pluginClass.classLoader
                while (cl != null) {
                    runCatching {
                        val method = cl!!.javaClass.getMethod("getURLs")

                        @Suppress("UNCHECKED_CAST")
                        val urls = method.invoke(cl) as? Array<java.net.URL> ?: emptyArray()
                        urls
                            .mapNotNull { url ->
                                runCatching { java.io.File(url.toURI()) }.getOrNull()?.takeIf { it.exists() }
                            }.let { addAll(it) }
                    }
                    cl = cl!!.parent
                }
            }.distinct()

        // Resolve KCE via a detached configuration (not attached to any compile/
        // runtime config) so the JARs are downloaded and cached without ever
        // appearing on the build classpath that KGP inspects.
        val kceConfig =
            project.configurations.detachedConfiguration(
                project.dependencies.create("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10"),
            )

        // Both collections are lazy — Gradle resolves them only when the worker
        // classpath is first consumed (at task execution, not at configuration time).
        task.workerClasspath.from(pluginClasspathFiles)
        task.workerClasspath.from(kceConfig)
    }
}
