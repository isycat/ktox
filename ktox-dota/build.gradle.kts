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
    description = "Kotlin Dota 2 addon/gamemode plugin: lua & panorama(JS, sass, dota.xml.kts)"
    url = "https://github.com/isycat/ktox"
    developerId = "isycat"
    license {
        name = "Apache-2.0"
        url = "https://github.com/isycat/ktox/blob/main/ktox-dota/LICENSE"
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":ktox-core"))
    implementation(project(":ktox-lua"))
    implementation(project(":ktox-js"))
    implementation(project(":ktox-panorama"))
    implementation(gradleApi())
    implementation("com.isycat:steam-utils:0.0.2")
    // NOTE: kotlin-compiler-embeddable is scoped as `compileOnly` because the
    // Kotlin Gradle Plugin already places the artifact on the build classpath at
    // runtime. Bundling it again as `implementation` would trigger a
    // duplicate-artifact warning (see https://kotl.in/gradle/internal-compiler-symbols).
    compileOnly("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
}

kotlin {
    jvmToolchain(21)
}

tasks.named<Test>("test") {
    useJUnit()
}

tasks.register<Exec>("docs") {
    description = "Serves the ktox-dota documentation locally using mkdocs. Requires mkdocs to be installed."
    workingDir = projectDir
    commandLine("python3", "-m", "mkdocs", "serve")
}

gradlePlugin {
    plugins {
        create("dotaAddon") {
            id = "com.isycat.ktox-dota"
            implementationClass = "com.isycat.ktox.dota.DotaAddonPlugin"
        }
    }
}
