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
    description = "Kotlin-to-Panorama transpiler Gradle plugin for Valve game UIs - JS (v8) and Sass"
    url = "https://github.com/isycat/ktox"
    developerId = "isycat"
    license {
        name = "AGPL-3.0-only"
        url = "https://github.com/isycat/ktox/blob/main/ktox-panorama/LICENSE"
    }
}

repositories {
    mavenCentral()
}

// The JS runtime tests execute emitted JS on the V8 Gradle supplies, never a node found on the machine.
apply(from = rootProject.file("gradle/ktox-v8.gradle.kts"))

dependencies {
    implementation(project(":ktox-js"))
    implementation(gradleApi())
    implementation("io.freefair.sass-java:io.freefair.sass-java.gradle.plugin:9.2.0")
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)
}

tasks.named<Test>("test") {
    useJUnitPlatform()
}

tasks.register<Exec>("docs") {
    description =
        "Serves the ktox-panorama documentation locally using mkdocs. Requires mkdocs to be installed."
    workingDir = projectDir
    commandLine("python3", "-m", "mkdocs", "serve")
}

gradlePlugin {
    plugins {
        create("ktoxPanorama") {
            id = "com.isycat.ktox-panorama"
            implementationClass = "com.isycat.ktox.panorama.KtoxPanoramaPlugin"
        }
    }
}
