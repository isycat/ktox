package com.isycat.dota

import com.isycat.dota.lua.CScriptPrecacheContext
import com.isycat.dota.lua.precacheUnitByNameSync
import com.isycat.dota.main

fun Precache(context: CScriptPrecacheContext) {
    precacheUnitByNameSync("npc_dota_hero_lich", context, null)
}

