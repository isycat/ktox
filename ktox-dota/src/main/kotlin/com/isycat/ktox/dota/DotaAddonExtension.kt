package com.isycat.ktox.dota

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property

/**
 * Extension DSL exposed as `dotaAddon { }` in the root project build script.
 *
 * All properties are optional — a bare `dotaAddon { }` block is valid. The plugin
 * provides sensible conventions for every property so that only real deviations
 * from the standard layout need to be configured.
 */
abstract class DotaAddonExtension {
    /** Logical name of the addon. Defaults to the Gradle project name. */
    abstract val projectName: Property<String>

    /**
     * Real Dota 2 addon content directory (e.g. `…/dota 2 beta/content/dota_addons/<name>`).
     * When not set, the plugin resolves the path via the Steam library locator.
     */
    abstract val contentDir: DirectoryProperty

    /**
     * Project-level directory containing static addon content (materials, models, panorama
     * layouts, images, styles, etc.) that should be copied verbatim to the Dota addon
     * content directory when running [syncContentToDota][com.isycat.ktox.dota.DotaAddonPlugin].
     *
     * Defaults to `content/` in the root project directory. If this directory does not
     * exist, it is silently skipped — no error is raised.
     *
     * Generated Panorama JS scripts are placed separately under
     * `content/panorama/scripts/custom_game/` and are never written here.
     */
    abstract val staticContentDir: DirectoryProperty

    /**
     * Real Dota 2 addon vscripts directory (e.g. `…/dota 2 beta/game/dota_addons/<name>/scripts/vscripts`).
     * When not set, the plugin falls back to a build-time placeholder.
     */
    abstract val vscriptsDir: DirectoryProperty

    /**
     * When `true` (the default), a root `addon_game_mode.lua` file that requires
     * `addon_init` is generated into the staged vscripts directory.
     */
    abstract val generateRootAddonLuaFile: Property<Boolean>

    /** When `true` (the default), the `:lua` child project is configured and built. */
    abstract val luaEnabled: Property<Boolean>

    /** When `true` (the default), the `:panorama` child project is configured and built. */
    abstract val panoramaEnabled: Property<Boolean>

    /** Gradle project path for the Lua sub-project. Defaults to `":lua"`. */
    abstract val luaProjectPath: Property<String>

    /** Gradle project path for the Panorama sub-project. Defaults to `":panorama"`. */
    abstract val panoramaProjectPath: Property<String>

    init {
        generateRootAddonLuaFile.convention(true)
        luaEnabled.convention(true)
        panoramaEnabled.convention(true)
        luaProjectPath.convention(":lua")
        panoramaProjectPath.convention(":panorama")
    }
}
