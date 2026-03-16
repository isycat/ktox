package com.isycat.dota

import com.isycat.dota.lua.CustomUI
import com.isycat.dota.lua.HeroList
import com.isycat.dota.lua.PlayerChat
import com.isycat.dota.lua.PlayerController
import com.isycat.dota.lua.PlayerID
import com.isycat.dota.lua.PlayerResource
import com.isycat.dota.lua.Vector
import com.isycat.dota.lua.createUnitByName
import com.isycat.dota.lua.listenToGameEvent
import com.isycat.dota.lua.msg

fun getActivePlayers(): List<PlayerController> =
    (0..PlayerResource.playerCount)
        .filter { PlayerResource.isValidPlayer(it) }
        .map { PlayerID(it) }
        .map { PlayerResource.getPlayer(it) }
        .filter { it != null }
        .map { it as PlayerController }
        .filter { it.isPlayer }
        .filter { it.isAlive }
        .filter { it.assignedHero.isAlive }

fun main() {
    msg("Hello from Kotlin Dota 2 Lua!")

    try {
        CustomUI.dynamicHudCreate(PlayerID(1), "", "", "")
    } catch (e: Exception) {
        println("Failed to create dynamic HUD. Expected! bs params")
    }

    val hero = HeroList.getHero(0)
    if (hero != null) {
        msg("First hero found: ${hero.unitName}")
        val hp = hero.health
        hero.health += 25
        msg("Hero health is now $hp")
    }

    listenToGameEvent(
        "player_chat",
        { event ->
            val zxc = event as PlayerChat
            println("Player ${event.playerid} said: ${event.text}")
            println("HELLO:) " + getActivePlayers().size)
            (0..PlayerResource.playerCount)
                .filter { PlayerResource.isValidPlayer(it) }
                .map { PlayerID(it) }
                .map { PlayerResource.getPlayer(it) }
                .filter { it != null }
                .map { it as PlayerController }
                .forEach {
                    println("alive: ${it.isAlive}")
                    println("hero: ${it.assignedHero.unitName}")
                    println("heroAlive: ${it.assignedHero.isAlive}")
                    println("isPlayer: ${it.isPlayer}")
                    println("team: ${it.team}")
                }
        },
        null,
    )
}
