plugins {
    kotlin("jvm") version "2.1.21"
    id("com.isycat.ktox.lua")
}

repositories {
    mavenCentral()
}

kotlinToLua {
    // Transpile only sources under the com.example package.
    includePackages.set(listOf("com.example"))
}
