group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    kotlin("jvm")
    `java-gradle-plugin`
    id("com.isycat.maven-central-publisher")
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-dota"
    name = "ktox Dota"
    description = "Root orchestration Gradle plugin for multi-project Dota 2 addon builds"
    url = "https://github.com/isycat/KotlinToLua"
    developerId = "isycat"
    license {
        name = "Apache-2.0"
        url = "https://github.com/isycat/KotlinToLua"
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":ktox-lua"))
    implementation(project(":ktox-js"))
    implementation(project(":ktox-panorama"))
    implementation(gradleApi())
    implementation("com.isycat:steam-utils:0.0.2")
}

kotlin {
    jvmToolchain(21)
}

gradlePlugin {
    plugins {
        create("dotaAddon") {
            id = "com.isycat.ktox-dota"
            implementationClass = "com.isycat.ktox.dota.DotaAddonPlugin"
        }
    }
}
