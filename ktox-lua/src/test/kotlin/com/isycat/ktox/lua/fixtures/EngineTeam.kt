package com.isycat.ktox.lua.fixtures

import com.isycat.ktox.annotations.NativeName

/**
 * An ENGINE enum, shaped like the dota bindings' own: the type names the engine's enum and each entry names the global
 * the engine defines for it, so a value of it is that global's NUMBER at run time and nothing else.
 *
 * [FIRST] is the engine's own range marker — `DOTA_TEAM_FIRST` IS `DOTA_TEAM_GOODGUYS`, value 2 — which is why a value
 * of 2 can only answer one of the two names.
 */
@NativeName("EngineTeam_t")
enum class EngineTeam(
    val value: Int,
) {
    @NativeName("ENGINE_TEAM_FIRST")
    FIRST(2),

    @NativeName("ENGINE_TEAM_GOODGUYS")
    GOODGUYS(2),

    @NativeName("ENGINE_TEAM_BADGUYS")
    BADGUYS(3),

    @NativeName("ENGINE_TEAM_NEUTRALS")
    NEUTRALS(4),
}

/** An engine enum with no aliases: every entry is a value of its own. */
@NativeName("EngineOrder_t")
enum class EngineOrder(
    val value: Int,
) {
    @NativeName("ENGINE_ORDER_NONE")
    NONE(0),

    @NativeName("ENGINE_ORDER_MOVE")
    MOVE(1),

    @NativeName("ENGINE_ORDER_STOP")
    STOP(2),
}
