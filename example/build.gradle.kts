plugins {
    kotlin("jvm") version "2.1.21"
    id("com.isycat.ktox.lua")
}

repositories {
    mavenCentral()
}

kotlinToLua {
    // Strip "com.example" from all paths so generated Lua sits at the project
    // root rather than nested under com/example/…
    rootNamespace.set("com.example")
    // Entry point executed by `./gradlew runLua`
    luaEntryPoint.set("Main.lua")
}
