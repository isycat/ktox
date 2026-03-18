plugins {
    id("com.isycat.ktox-dota")
}

dotaAddon {
    projectName = "my_addon"

    generateRootAddonLuaFile = true

    luaEnabled = true
    panoramaEnabled = true
}
