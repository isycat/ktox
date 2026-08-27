package com.isycat.ktox.lua.fixtures

import com.isycat.ktox.annotations.NativeName

/**
 * Test stand-in for a bare-global engine enum: entries carry `@NativeName` globals that a given
 * VM may or may not define, and `value` carries the number those globals stand for.
 */
enum class WireStatus(
    val value: Int,
) {
    @NativeName("WIRE_STATUS_NONE")
    NONE(0),

    @NativeName("WIRE_STATUS_LIVE")
    LIVE(7),
}
