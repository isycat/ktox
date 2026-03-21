group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    kotlin("jvm")
    `java-gradle-plugin`
    id("com.isycat.maven-central-publisher")
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-panorama"
    name = "ktox Panorama"
    description = "Kotlin-to-Panorama JS transpiler Gradle plugin for Dota 2 addon UI"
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
    implementation(project(":ktox-js"))
    implementation(gradleApi())
    implementation("io.freefair.sass-java:io.freefair.sass-java.gradle.plugin:9.2.0")
    compileOnly(kotlin("gradle-plugin"))
}

kotlin {
    jvmToolchain(21)
}

gradlePlugin {
    plugins {
        create("ktoxPanorama") {
            id = "com.isycat.ktox-panorama"
            implementationClass = "com.isycat.ktox.panorama.KtoxPanoramaPlugin"
        }
    }
}
