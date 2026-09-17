package com.isycat.ktox.lua.fixtures

import com.isycat.ktox.annotations.NativeName

/**
 * A PROGRAM's own enum whose entries are renamed — the shape a consumer writes (pocket2's `ItemType`), and the one
 * [EngineTeam] is not: no class-level `@NativeName`, so the host declares nothing and ktox EMITS the enum, as a table
 * whose members hold the renamed values and whose own name and ordinal tables answer for them.
 *
 * Nothing about such an enum is the host's, so the native-enum lowering must leave it alone: it once claimed this
 * shape and wrote comparisons against globals named `reserveUnit`, which no VM defines.
 */
enum class ShopItemType {
    @NativeName("reserveUnit")
    RESERVE_UNIT,

    @NativeName("prestigeUnit")
    PRESTIGE_UNIT,
}
