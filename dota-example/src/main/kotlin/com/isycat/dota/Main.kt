package com.isycat.dota

import com.isycat.dota.lua.CustomUI
import com.isycat.dota.lua.HeroList
import com.isycat.dota.lua.PlayerID
import com.isycat.dota.lua.msg

fun main() {
    msg("Hello from Kotlin Dota 2 Lua!")

    CustomUI.dynamicHudCreate(PlayerID(1), "", "", "")

    val hero = HeroList.getHero(0)
    if (hero != null) {
        msg("First hero found: ${hero.unitName}")
        val hp = hero.health
        hero.health += 25
        msg("Hero health is now $hp")
    }
}
