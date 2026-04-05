package com.isycat.ktox.dota

import com.isycat.ktox.js.Js
import com.isycat.ktox.js.gradle.TranspileKotlinToJsTask
import com.isycat.ktox.js.targets.v8.KotlinToV8JsExtension
import com.isycat.ktox.lua.KotlinToLuaExtension
import com.isycat.ktox.lua.Lua
import com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask
import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * Gradle plugin that turns a Kotlin module into a **ktox shared library** for Dota addons —
 * a module whose transpiled output (Lua, JS) is bundled in the JAR and automatically
 * deployed to every consuming module, without requiring per-file `@KtoxLibrarySource`
 * annotations.
 *
 * ## What this plugin does
 *
 * 1. Applies the language plugins for each entry in [DotaSharedExtension.outputs]:
 *    - [Lua]`::class` → `com.isycat.ktox.lua`
 *    - [Js]`::class`  → `com.isycat.ktox.js.v8`
 *
 * 2. Propagates [DotaSharedExtension.rootNamespace] to every registered
 *    transpile task as a *convention* (user overrides in `kotlinToLua {}` /
 *    `kotlinToV8Js {}` take precedence).
 *
 * 3. Sets `treatAllAsLibrarySource = true` on every selected transpile task so
 *    that all transpiled files are bundled in the JAR descriptor automatically.
 *
 * 4. Sets `copyKtoxLib = false` on every transpile task — the runtime library
 *    file (`ktox-lib.lua`, `ktox-lib.js`) is the responsibility of the consuming
 *    module, not of shared libraries.
 *
 * 5. Wires task-ordering constraints between the language transpile tasks so
 *    that Gradle's implicit-dependency validation is satisfied without any
 *    user-facing `dependsOn` declarations.
 *
 * Plugin id: `com.isycat.ktox-dota.shared`
 */
class DotaSharedPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        // Apply language plugins eagerly so that the per-language DSL blocks
        // (kotlinToLua {}, kotlinToV8Js {}) are available in the same build script.
        project.pluginManager.apply("com.isycat.ktox.lua")
        project.pluginManager.apply("com.isycat.ktox.js.v8")

        val ext = project.extensions.create("kotlinShared", DotaSharedExtension::class.java)

        project.afterEvaluate {
            val selectedIds = ext.outputs.map { it.simpleName?.lowercase() ?: "" }.toSet()
            val luaSelected = selectedIds.isEmpty() || "lua" in selectedIds
            val jsSelected = selectedIds.isEmpty() || "js" in selectedIds

            val rootNs = ext.rootNamespace.get()

            // Propagate shared rootNamespace as convention to each language extension
            // so per-language overrides in kotlinToLua{}/kotlinToV8Js{} still win.
            if (luaSelected) {
                project.extensions.findByType(KotlinToLuaExtension::class.java)?.let { luaExt ->
                    if (rootNs.isNotEmpty()) luaExt.rootNamespace.convention(rootNs)
                }
                project.tasks.withType(TranspileKotlinToLuaTask::class.java).configureEach { task ->
                    task.treatAllAsLibrarySource.set(true)
                    task.copyKtoxLib.set(false)
                }
            }

            if (jsSelected) {
                project.extensions.findByType(KotlinToV8JsExtension::class.java)?.let { jsExt ->
                    if (rootNs.isNotEmpty()) jsExt.rootNamespace.convention(rootNs)
                }
                project.tasks.withType(TranspileKotlinToJsTask::class.java).configureEach { task ->
                    task.treatAllAsLibrarySource.set(true)
                    task.copyKtoxLib.set(false)
                }
            }

            // Wire task ordering: KtoxPluginSupport.wireKtoxLibraryResources() adds each
            // transpile task's libraryResourcesDirectory to main.resources, which then
            // appears in the other task's sourceDirectories via allSource.srcDirs. Declaring
            // an explicit dependency satisfies Gradle's task-output validation transparently.
            if (luaSelected && jsSelected) {
                project.tasks.named("transpileKotlinToV8Js") { task ->
                    task.dependsOn("transpileKotlinToLua")
                }
            }
        }
    }
}
