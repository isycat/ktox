-- package: com.isycat.dota

require("ktox-lib")
ktox_sourcemap_traceback(debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or "", "Main.kt", {["1-6"]=1,["7"]=7,["8"]=9,["9"]=10,["10"]=11,["11"]=12,["12"]=13,["13-19"]=14}, "com.isycat.dota")

local function main()
    msg("Hello from Kotlin Dota 2 Lua!")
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
