group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    kotlin("jvm")
    `java-gradle-plugin`
    id("com.isycat.maven-central-publisher")
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-lua"
    name = "ktox Lua"
    description = "Kotlin-to-Lua transpiler Gradle plugin"
    url = "https://github.com/isycat/ktox"
    developerId = "isycat"
    license {
        name = "Apache-2.0"
        url = "https://github.com/isycat/ktox/blob/main/ktox-lua/LICENSE"
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":ktox-core"))
    implementation(project(":ktox-annotations"))
    testImplementation(project(":ktox-annotations"))
    implementation(gradleApi())
    // NOTE: kotlin-compiler-embeddable must be `implementation` (not `compileOnly`).
    // When this plugin is consumed via a Gradle composite build (includeBuild),
    // each included build's plugins run in an ISOLATED classloader.  With
    // `compileOnly` the JARs are absent from that classloader and the task
    // action fails with NoClassDefFoundError at runtime.  Keeping `implementation`
    // bundles the embeddable with the plugin and avoids the isolation problem.
    // The "artifact present in build classpath" warning from the Kotlin Gradle
    // Plugin is expected — this plugin intentionally uses internal compiler APIs
    // for PSI-based source parsing.
    implementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
    implementation("org.luaj:luaj-jse:3.0.1")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
}

kotlin {
    jvmToolchain(21)
}

tasks.named<Test>("test") {
    dependsOn(":ktox-core:test")
    useJUnit()
}

tasks.register<Exec>("docs") {
    description = "Serves the ktox-lua documentation locally using mkdocs. Requires mkdocs to be installed."
    workingDir = projectDir
    commandLine("python3", "-m", "mkdocs", "serve")
}

gradlePlugin {
    plugins {
        create("kotlinToLua") {
            id = "com.isycat.ktox.lua"
            implementationClass = "com.isycat.ktox.lua.KotlinToLuaPlugin"
        }
        create("kotlinToLuaHyphen") {
            id = "com.isycat.ktox-lua"
            implementationClass = "com.isycat.ktox.lua.KotlinToLuaPlugin"
        }
    }
}
