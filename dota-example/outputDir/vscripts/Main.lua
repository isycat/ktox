-- package: com.isycat.dota

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "Main.kt", {["1-26"]=1,["27"]=26,["28-32"]=28,["33-34"]=31,["35"]=34,["36"]=35,["37"]=36,["38"]=37,["39"]=38,["40-41"]=39,["42-68"]=42}, "com.isycat.dota")

function getActivePlayers()
    return ktox_filter(ktox_filter(ktox_filter(ktox_map(ktox_filter(ktox_map(ktox_map(ktox_filter(({0, PlayerResource:GetPlayerCount()}), function(it)
        return PlayerResource:IsValidPlayer(it)
    end), function(it)
        return it
    end), function(it)
        return PlayerResource:GetPlayer(it)
    end), function(it)
        return it ~= nil
    end), function(it)
        return it
    end), function(it)
        return it.isPlayer
    end), function(it)
        return it.isAlive
    end), function(it)
        return it.assignedHero.isAlive
    end)
end

local function main()
    Msg("Hello from Kotlin Dota 2 Lua!")
    local __ok, __err = pcall(function()
        CustomUI:DynamicHud_Create(1, "", "", "")
    end)
    if not __ok then
        local e = __err
        println("Failed to create dynamic HUD. Expected! bs params")
    end
    local hero = HeroList:GetHero(0)
    if hero ~= nil then
        Msg("First hero found: " .. tostring(hero:GetUnitName()))
        local hp = hero:GetHealth()
        hero:SetHealth(hero:GetHealth() + 25)
        Msg("Hero health is now " .. tostring(string(it.team))
        end)
    end, nil)
end


-- Auto-generated call to main function
main()
