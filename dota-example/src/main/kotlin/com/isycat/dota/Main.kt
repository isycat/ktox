package com.isycat.dota

import com.isycat.dota.lua.HeroList
import com.isycat.dota.lua.msg

fun main() {
    msg("Hello from Kotlin Dota 2 Lua!")

    val hero = HeroList.getHero(0)
    if (hero != null) {
        msg("First hero found: ${hero.unitName}")
        val hp = hero.health
        hero.health += 25
        msg("Hero health is now $hp")
    }
}
