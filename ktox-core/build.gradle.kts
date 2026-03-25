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
    // KotlinParser (and downstream tools such as ktox-lua). Scoped as `compileOnly`
    // because the Kotlin Gradle Plugin already places the artifact on the build
    // classpath at runtime, so bundling it again would trigger a duplicate-artifact
    // warning (see https://kotl.in/gradle/internal-compiler-symbols).
    compileOnly("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
    implementation(kotlin("reflect"))
    // Gradle API is needed for the abstract KtoxTranspileTask base class.
    compileOnly(gradleApi())
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
}

kotlin {
    jvmToolchain(21)
}
