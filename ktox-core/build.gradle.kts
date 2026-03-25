group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    `java-library`
    kotlin("jvm") version "2.3.10"
    id("com.isycat.maven-central-publisher") version "1.0.0"
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-core"
    name = "ktox Core"
    description = "Core library for Kotlin-to-X transpilers"
    url = "https://github.com/isycat/ktox"
    developerId = "isycat"
    license {
        name = "Apache-2.0"
        url = "https://github.com/isycat/ktox/blob/main/ktox-core/LICENSE"
    }
}

repositories {
    mavenCentral()
}

dependencies {
    api(project(":ktox-annotations"))
    // kotlin-compiler-embeddable provides the PSI / KtPsiFactory APIs used by
    // KotlinParser (and downstream tools such as ktox-lua).  The dependency is
    // scoped as `implementation` rather than `compileOnly` so that it is present
    // when ktox is consumed inside a Gradle composite build via an isolated
    // classloader (identical reasoning to the note in ktox-lua/build.gradle.kts).
    implementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
    implementation(kotlin("reflect"))
    // Gradle API is needed for the abstract KtoxTranspileTask base class.
    compileOnly(gradleApi())
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)
}
