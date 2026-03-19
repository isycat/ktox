plugins {
    id("com.isycat.ktox-dota")
}

dotaAddon {
    projectName = "ktoxtest" // [optional] overrides value of project name (ktox-dota-example)
    generateRootAddonLuaFile = false // [optional] we have addon_game_mode.kt
}
