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
        name = "AGPL-3.0-only"
        url = "https://github.com/isycat/ktox/blob/main/ktox-core/LICENSE"
    }
}

repositories {
    mavenCentral()
}

dependencies {
    api(project(":ktox-annotations"))
    // The runtime library (KtoxKotlinRuntime.libraryRoots): its classes are what the frontend resolves a program's
    // sequence calls against, found on this module's own classpath. Nothing here compiles against it.
    runtimeOnly(project(":ktox-runtime"))
    // kotlin-compiler-embeddable provides the PSI / KtPsiFactory APIs used by
    // KotlinParser (and downstream tools such as ktox-lua). `compileOnly` is correct
    // here: at task execution time, KCE is loaded by the classloader-isolated Worker
    // (see KtoxPluginSupport.wireWorkerClasspath), so it must NOT be on the plugin's
    // own build classpath (which would re-trigger the KGP duplicate-artifact warning).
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

tasks.test {
    // LanguageModulesRenderOnlyTest counts what every language module's sources ask core: they are this task's inputs.
    inputs
        .files(
            fileTree(rootDir) {
                include("ktox-*/src/main/kotlin/**/*.kt")
                exclude("ktox-core/**", "ktox-annotations/**")
            },
        ).withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("languageModuleSources")
}
