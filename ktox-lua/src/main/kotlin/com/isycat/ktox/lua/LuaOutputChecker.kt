package com.isycat.ktox.lua

import org.luaj.vm2.LuaError
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File

/**
 * Compile-checks emitted `.lua` with the bundled LuaJ — load only, nothing executes. Shared by the
 * `checkLuaOutput` Gradle task (whole output dir on `check`) and dev watchers (the single
 * re-transpiled file per save), so both paths give the same verdict.
 */
object LuaOutputChecker {
    private val globals by lazy { JsePlatform.standardGlobals() }

    /** The first line of the parse error for [file], or null when it compiles clean. */
    @Synchronized
    fun checkFile(file: File): String? =
        try {
            globals.load(file.readText(), "@${file.name}")
            null
        } catch (e: LuaError) {
            e.message?.lineSequence()?.firstOrNull() ?: "parse error"
        }
}
