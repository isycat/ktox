package com.isycat.dota

import com.isycat.dota.lua.CustomUI
import com.isycat.dota.lua.EntityIndex
import com.isycat.dota.lua.HeroList
import com.isycat.dota.lua.PlayerChat
import com.isycat.dota.lua.PlayerID
import com.isycat.dota.lua.Vector
import com.isycat.dota.lua.createUnitByName
import com.isycat.dota.lua.listenToGameEvent
import com.isycat.dota.lua.msg
import com.isycat.dota.lua.playerInstanceFromIndex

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

    listenToGameEvent("player_chat", { event ->
        val zxc = event as PlayerChat
        println("Player ${event.playerid} said: ${event.text}")
        createUnitByName(
            "npc_dota_hero_antimage",
            Vector(0f, 0f, 0f),
            true,
            playerInstanceFromIndex(EntityIndex(0)),
            playerInstanceFromIndex(EntityIndex(0)),
            playerInstanceFromIndex(EntityIndex(0))?.team!!,
        )
        createUnitByName(
            "npc_dota_hero_antimage",
            Vector(0f, 0f, 0f),
            npcOwner = playerInstanceFromIndex(EntityIndex(0)),
            entityOwner = playerInstanceFromIndex(EntityIndex(0)),
            team = playerInstanceFromIndex(EntityIndex(0))?.team!!,
            findClearSpace = true,
        )

    }, null)
}
