group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    kotlin("jvm")
    id("com.isycat.maven-central-publisher")
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-dota-lib"
    name = "ktox Dota library"
    description = "Kotlin definitions and pre-compiled Lua/JS sources for the ktox Dota library"
    url = "https://github.com/isycat/ktox"
    developerId = "isycat"
    license {
        name = "Apache-2.0"
        url = "https://github.com/isycat/ktox/blob/main/ktox-dota-lib/LICENSE"
    }
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly(project(":ktox-annotations"))
    // Provides GameEvent, EventKey, listenToGameEvent and other Dota VScript types.
    implementation("com.isycat.dota:lua-types:0.0.13")
}

kotlin {
    jvmToolchain(21)
}
