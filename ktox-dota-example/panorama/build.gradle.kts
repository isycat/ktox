import com.isycat.ktox.js.gradle.TranspileKotlinToJsTask

plugins {
    kotlin("jvm") version "2.3.10"
    id("com.isycat.ktox-panorama")
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly("com.isycat:ktox-js")
    implementation("com.isycat.dota:panorama-types:0.0.12")
}

ktoxPanorama {
    rootNamespace = "com.isycat.dotaaddon.panorama"
}
