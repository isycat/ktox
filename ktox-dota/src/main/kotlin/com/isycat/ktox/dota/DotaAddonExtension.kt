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
     * Root project source content directory — the single source of truth for all addon content.
     * Defaults to `content/` in the root project directory.
     *
     * This directory is synced verbatim to the live Dota addon content directory by
     * `syncContentToDota`. It should contain:
     * - Committed static assets: materials, models, particles, panorama images, etc.
     * - Gitignored generated sub-paths written by the panorama build:
     *   - `panorama/scripts/custom_game/` ← transpiled JS
     *   - `panorama/layout/`              ← copied layout XML
     *   - `panorama/styles/`              ← copied CSS/Sass output
     *
     * A `content/panorama/.gitignore` that ignores `scripts/`, `layout/`, and `styles/`
     * keeps generated artifacts out of version control while leaving the rest committed.
     */
    abstract val addonContentDir: DirectoryProperty

    /**
     * Real Dota 2 addon vscripts directory (e.g. `…/dota 2 beta/game/dota_addons/<name>/scripts/vscripts`).
     * When not set, the plugin resolves the path via the Steam library locator.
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

    /**
     * When `true`, the `dev` task emits detailed per-phase timing logs during hot-path
     * transpilation (parse time, symbol-index rebuild time, file-write time, etc.).
     * Defaults to `false` — only the start/trigger and stop+elapsed statements are logged.
     */
    abstract val detailedPerformanceLogging: Property<Boolean>

    /**
     * Version of the `com.isycat.dota:lua-types` library to add as an `implementation`
     * dependency to the Lua sub-project. When not set, the library is not added automatically
     * and the Lua sub-project is responsible for declaring the dependency itself.
     */
    abstract val dotaLuaTypesVersion: Property<String>

    /**
     * Version of the `com.isycat.dota:panorama-types` library to add as an `implementation`
     * dependency to the Panorama sub-project. When not set, the library is not added
     * automatically and the Panorama sub-project is responsible for declaring the dependency
     * itself.
     */
    abstract val dotaPanoramaTypesVersion: Property<String>

    init {
        generateRootAddonLuaFile.convention(true)
        luaEnabled.convention(true)
        panoramaEnabled.convention(true)
        luaProjectPath.convention(":lua")
        panoramaProjectPath.convention(":panorama")
        detailedPerformanceLogging.convention(false)
    }
}
