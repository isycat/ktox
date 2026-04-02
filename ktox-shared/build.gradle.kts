group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    kotlin("jvm")
    `java-gradle-plugin`
    id("com.isycat.maven-central-publisher")
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-shared"
    name = "ktox Shared"
    description = "Kotlin-to-multi-target shared library Gradle plugin for ktox"
    url = "https://github.com/isycat/ktox"
    developerId = "isycat"
    license {
        name = "Apache-2.0"
        url = "https://github.com/isycat/ktox/blob/main/ktox-shared/LICENSE"
    }
}

repositories {
    mavenCentral()
}

dependencies {
    // api so that Lua and Js LanguageType sub-interfaces are accessible in
    // consumers' build scripts (e.g. `outputs = listOf(Lua::class, Js::class)`).
    api(project(":ktox-lua"))
    api(project(":ktox-js"))
    implementation(gradleApi())
}

kotlin {
    jvmToolchain(21)
}

gradlePlugin {
    plugins {
        create("ktoxShared") {
            id = "com.isycat.ktox.shared"
            implementationClass = "com.isycat.ktox.shared.KtoxSharedPlugin"
        }
    }
}
