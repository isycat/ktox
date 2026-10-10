// The conformance corpus: Kotlin programs every ktox backend transpiles and runs, and must answer as the JVM answers.
// Each program is one file under src/main/kotlin/conformance, in a package of its own, declaring `fun probe(): String`.
// This module compiles them for the JVM; each backend's ConformanceTest reads the same files, transpiles them, runs
// them on its target and compares. Never published.
plugins {
    kotlin("jvm")
}

repositories {
    mavenCentral()
}

dependencies {
    // A program may be a data file (`@file:KtoxDataFile`): the annotation compiles on the JVM as it does in a program.
    implementation(project(":ktox-annotations"))
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)
}

tasks.named<Test>("test") {
    useJUnit()
    systemProperty("ktox.conformance.dir", file("src/main/kotlin/conformance").absolutePath)
}
