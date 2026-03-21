plugins {
    kotlin("jvm")
    id("com.isycat.ktox-panorama")
}

dependencies {
    val dotaTypesVersion: String by project
    compileOnly("com.isycat:ktox-js")
    implementation("com.isycat.dota:panorama-types:$dotaTypesVersion")
}

ktoxPanorama {
    rootNamespace = "com.isycat.dotaaddon.panorama"
}
