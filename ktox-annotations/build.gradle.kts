group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    `java-library`
    kotlin("jvm") version "2.3.10"

    id("com.isycat.maven-central-publisher") version "1.0.0"
}
mavenCentralPublishing {
    artifactId = "ktox-annotations"
    groupId = "com.isycat"
    name = "ktox Annotations"
    description = "Annotations for Kotlin-to-X transpilers"
    url = "https://github.com/isycat/ktox"
    developerId = "isycat"
    license {
        name = "Apache-2.0"
        url = "https://github.com/isycat/ktox/blob/main/ktox-annotations/LICENSE"
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(kotlin("stdlib"))
}

kotlin {
    jvmToolchain(21)
}
