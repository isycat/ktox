group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    kotlin("jvm")
    `java-gradle-plugin`
    id("com.isycat.maven-central-publisher")
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-js"
    name = "ktox JS"
    description = "Kotlin-to-JavaScript transpiler Gradle plugin"
    url = "https://github.com/isycat/ktox"
    developerId = "isycat"
    license {
        name = "Apache-2.0"
        url = "https://github.com/isycat/ktox/blob/main/ktox-js/LICENSE"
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
    // each included build's plugins run in an ISOLATED classloader. With
    // `compileOnly` the JARs are absent from that classloader and the task
    // action fails with NoClassDefFoundError at runtime. Keeping `implementation`
    // bundles the embeddable with the plugin and avoids the isolation problem.
    implementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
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
    description = "Serves the ktox-js documentation locally using mkdocs. Requires mkdocs to be installed."
    workingDir = projectDir
    commandLine("python3", "-m", "mkdocs", "serve")
}

gradlePlugin {
    plugins {
        create("kotlinToJs") {
            id = "com.isycat.ktox.js"
            implementationClass = "com.isycat.ktox.js.KotlinToJsPlugin"
        }
        create("kotlinToV8Js") {
            id = "com.isycat.ktox.js.v8"
            implementationClass = "com.isycat.ktox.js.targets.v8.V8JsPlugin"
        }
    }
}
