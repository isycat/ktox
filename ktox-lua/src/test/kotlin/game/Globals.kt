package game

import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.annotations.externalSource

/**
 * Compiled test dependency modeling engine GLOBALS declared as top-level extern vals —
 * the dota-lua-types pattern (`@get:NativeName("IsServer") val isServer: Boolean`).
 * Reading such a property must emit a CALL (`IsServer()`), never a bare token
 * (`IsServer` — an engine FUNCTION, so bare reads are always-truthy; KTOX-ISSUES #6).
 */
@get:NativeName("IsServer")
val isServer: Boolean
    get() = externalSource()

@get:NativeName("GetWorldMinX")
val worldMinX: Float
    get() = externalSource()
