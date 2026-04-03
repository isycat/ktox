-- package: com.isycat.dota

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "Main.kt", {["1-28"]=1,["29"]=26,["30-34"]=28,["35-36"]=31,["37"]=34,["38"]=35,["39"]=36,["40"]=37,["41"]=38,["42-43"]=39,["44-84"]=42}, "com.isycat.dota")
ktox_require("PlayerID")

---@return table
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
        return it:IsPlayer()
    end), function(it)
        return it:IsAlive()
    end), function(it)
        return it:GetAssignedHero():IsAlive()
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
        Msg("Hero health is now " .. tostring(hp))
    end
    ListenToGameEvent("player_chat", function(event)
        local zxc = event
        println("Player " .. tostring(event.playerid) .. " said: " .. tostring(event.text))
        println("HELLO:) " .. #(getActivePlayers()))
        ktox_forEach(ktox_map(ktox_filter(ktox_map(ktox_map(ktox_filter(({0, PlayerResource:GetPlayerCount()}), function(it)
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
            println("alive: " .. tostring(it:IsAlive()))
            println("PlayerResource: " .. tostring(PlayerResource))
            println("hero: " .. tostring(it:GetAssignedHero():GetUnitName()))
            println("heroAlive: " .. tostring(it:GetAssignedHero():IsAlive()))
            println("isPlayer: " .. tostring(it:IsPlayer()))
            return println("team: " .. tostring(it:GetTeam()))
        end)
        ktox_forEach(getActivePlayers(), function(it)
            println("alive: " .. tostring(it:IsAlive()))
            println("PlayerResource: " .. tostring(PlayerResource))
            println("hero: " .. tostring(it:GetAssignedHero():GetUnitName()))
            println("heroAlive: " .. tostring(it:GetAssignedHero():IsAlive()))
            println("isPlayer: " .. tostring(it:IsPlayer()))
            return println("team: " .. tostring(it:GetTeam()))
        end)
        local player0 = PlayerResource:GetPlayer(event.playerid)
        local p0Team = player0:GetTeam()
        CreateUnitByName("npc_dota_hero_lich", Vector(0, 0, 0), true, player0:GetAssignedHero(), player0, p0Team)
        CreateUnitByName("npc_dota_hero_antimage", Vector(0, 0, 0), true, player0:GetAssignedHero(), player0, p0Team)
        return CreateUnitByName("npc_dota_hero_antimage", Vector(0, 0, 0), true, player0, player0, player0 and player0:GetTeam())
    end, nil)
end


-- Auto-generated call to main function
main()
