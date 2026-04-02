@file:KtoxLibrarySource(language = Lua::class)
@file:KtoxLibrarySource(language = Js::class)

package com.isycat.dotaaddon.shared

import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.js.Js
import com.isycat.ktox.lua.Lua

/**
 * Shared constants and utilities used by both the Lua game-logic module
 * and the Panorama UI module.
 *
 * Annotated with [@KtoxLibrarySource] for both [Lua] and [Js] so that the
 * auto-transpiled output files (`shared/AddonInfo.lua` and `shared/AddonInfo.js`)
 * are bundled in this module's JAR and automatically deployed to the consuming
 * modules' output directories at transpile time.
 */
object AddonInfo {
    const val NAME = "ktoxtest"
    const val VERSION = "1.0.0"

    fun getWelcomeMessage(): String = "Hello from $NAME v$VERSION!"
}
