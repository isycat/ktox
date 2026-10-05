plugins {
    `java-library`
    kotlin("jvm") version "2.3.10"
    id("com.isycat.maven-central-publisher") version "1.0.0"
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-runtime"
    name = "ktox Runtime"
    description = "The part of Kotlin's standard library ktox answers in Kotlin, transpiled with every target"
    url = "https://github.com/isycat/ktox"
    developerId = "isycat"
    license {
        name = "Apache-2.0"
        url = "https://github.com/isycat/ktox/blob/main/ktox-runtime/LICENSE"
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
