-- package: com.isycat.dota

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "Main.kt", {["1-6"]=1,["7"]=15,["8"]=17,["9"]=19,["10"]=20,["11"]=21,["12"]=22,["13"]=23,["14-15"]=24,["16-26"]=27}, "com.isycat.dota")

local function main()
    Msg("Hello from Kotlin Dota 2 Lua!")
    CustomUI:DynamicHud_Create(1, "", "", "")
    local hero = HeroList:GetHero(0)
    if hero ~= nil then
        Msg("First hero found: " .. tostring(hero:GetUnitName()))
        local hp = hero:GetHealth()
        hero:SetHealth(ktox_plusAssign(hero:GetHealth(), 25))
        Msg("Hero health is now " .. tostring(hp))
    end
    ListenToGameEvent("player_chat", function(event)
        local zxc = event
        println("Player " .. tostring(event.playerid) .. " said: " .. tostring(event.text))
        CreateUnitByName("npc_dota_hero_antimage", Vector(0, 0, 0), true, PlayerInstanceFromIndex(0), PlayerInstanceFromIndex(0), PlayerInstanceFromIndex(0) and PlayerInstanceFromIndex(0).team)
        return CreateUnitByName("npc_dota_hero_antimage", Vector(0, 0, 0), PlayerInstanceFromIndex(0), PlayerInstanceFromIndex(0), PlayerInstanceFromIndex(0) and PlayerInstanceFromIndex(0).team, true)
    end, nil)
end


-- Auto-generated call to main function
main()
