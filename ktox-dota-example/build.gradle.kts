plugins {
    id("com.isycat.ktox-dota")
}

dotaAddon {
    projectName = "ktoxtest"

    generateRootAddonLuaFile = true

    luaEnabled = true
    panoramaEnabled = true
}
