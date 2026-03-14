-- package: com.isycat.dota

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "Main.kt", {["1-6"]=1,["7"]=9,["8"]=11,["9"]=13,["10"]=14,["11"]=15,["12"]=16,["13"]=17,["14-20"]=18}, "com.isycat.dota")

local function main()
    msg("Hello from Kotlin Dota 2 Lua!")
    CustomUI:dynamicHudCreate(PlayerID:new(1), "", "", "")
    local hero = HeroList:GetHero(0)
    if hero ~= nil then
        msg("First hero found: " .. tostring(hero:GetUnitName()))
        local hp = hero:GetHealth()
        hero:SetHealth(ktox_plusAssign(hero:GetHealth(), 25))
        msg("Hero health is now " .. tostring(hp))
    end
end


-- Auto-generated call to main function
main()
