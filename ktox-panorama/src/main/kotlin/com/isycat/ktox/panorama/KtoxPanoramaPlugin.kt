package com.isycat.ktox.panorama

import com.isycat.ktox.js.targets.v8.KotlinToV8JsExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property

/**
 * Gradle plugin that adds Kotlin-to-Panorama JS transpilation support for Dota 2 addon UI.
 *
 * Wraps [com.isycat.ktox.js.targets.v8.V8JsPlugin] and exposes a dedicated
 * [KtoxPanoramaExtension] DSL. The [KtoxPanoramaExtension.outputDirectory] is
 * forwarded to the underlying V8 JS plugin's output directory so that the
 * [com.isycat.ktox.dota.DotaAddonPlugin] can redirect output into the addon content directory.
 *
 * Plugin id: `com.isycat.ktox-panorama`
 */
class KtoxPanoramaPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.pluginManager.apply("com.isycat.ktox.js.v8")

        val ext = project.extensions.create("ktoxPanorama", KtoxPanoramaExtension::class.java)

        ext.outputDirectory.convention(project.layout.buildDirectory.dir("generated/panorama"))

        project.afterEvaluate {
            val v8Ext = project.extensions.getByType(KotlinToV8JsExtension::class.java)
            v8Ext.outputDirectory.convention(ext.outputDirectory)
            v8Ext.rootNamespace.convention(ext.rootNamespace)
        }
    }
}

/** Extension DSL exposed as `ktoxPanorama { }` in the consumer build script. */
abstract class KtoxPanoramaExtension {
    /**
     * Directory where generated Panorama JS files are written.
     * Defaults to `<buildDir>/generated/panorama`.
     *
     * When consumed via [com.isycat.ktox.dota.DotaAddonPlugin], this is automatically
     * redirected to `<rootProject>/content/panorama/scripts/custom_game/` so that the
     * root project's content directory is the single source of truth for all addon content.
     */
    abstract val outputDirectory: DirectoryProperty

    /**
     * Root package namespace for the Panorama project. When set, this prefix is stripped
     * from output file paths so generated JS is relative to the project root.
     *
     * Example: `rootNamespace.set("com.example.myaddon.panorama")`
     */
    abstract val rootNamespace: Property<String>

    init {
        rootNamespace.convention("")
    }
}
