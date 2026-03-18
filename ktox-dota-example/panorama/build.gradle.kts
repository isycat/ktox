plugins {
    kotlin("jvm") version "2.3.10"
    id("com.isycat.ktox-panorama")
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly("com.isycat:ktox-js")
}

ktoxPanorama {
    // outputDirectory is managed by the root ktox-dota plugin
    rootNamespace = "com.isycat.dotaaddon.panorama"
}
