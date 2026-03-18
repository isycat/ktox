-- package: com.isycat.dota

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "addon_game_mode.kt", {["1-7"]=1,["8-10"]=8}, "com.isycat.dota")
ktox_require("Main")

function Precache(context)
    PrecacheUnitByNameSync("npc_dota_hero_lich", context, nil)
end

