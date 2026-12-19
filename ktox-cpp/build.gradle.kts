group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    kotlin("jvm")
    `java-gradle-plugin`
    id("com.isycat.maven-central-publisher")
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-cpp"
    name = "ktox C++"
    description = "Kotlin-to-C++ transpiler Gradle plugin"
    url = "https://github.com/isycat/ktox"
    developerId = "isycat"
    license {
        name = "AGPL-3.0-only"
        url = "https://github.com/isycat/ktox/blob/main/ktox-cpp/LICENSE"
    }
}

repositories {
    mavenCentral()
}

// The C++ tests compile and run emitted C++ with the Zig release Gradle supplies, never a compiler found on the machine.
apply(from = rootProject.file("gradle/ktox-zig.gradle.kts"))

dependencies {
    api(project(":ktox-core"))
    api(project(":ktox-annotations"))
    testImplementation(project(":ktox-annotations"))
    implementation(gradleApi())
    // Linux and macOS Zig releases are xz-compressed tarballs, which Gradle's archive support does not decompress.
    implementation("org.tukaani:xz:1.10")
    compileOnly("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
    testImplementation(kotlin("test"))
    testImplementation(project(":ktox-conformance"))
    testImplementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
}

kotlin {
    jvmToolchain(21)
}

tasks.named<Test>("test") {
    dependsOn(":ktox-core:test")
    useJUnit()
    // Every file a test emits goes through its target's own loader (core's KtoxEmissionCheck; the verifier is this
    // module's test source set's): a test pinning text its target cannot load fails. Each
    // header is compiled, so the classes run in parallel JVMs.
    systemProperty("ktox.verifyEmission", "true")
    // The conformance corpus (ktox-conformance): its programs are this suite's ConformanceTest, and its classes answer them.
    // The corpus the conformance tests read: ktox-conformance's, or the directory `-Dktox.conformance.corpus=<dir>` names
    // (a few programs copied there run alone; their JVM answers are still ktox-conformance's compiled classes).
    systemProperty(
        "ktox.conformance.dir",
        System.getProperty("ktox.conformance.corpus") ?: project(":ktox-conformance").file("src/main/kotlin/conformance").absolutePath,
    )
    inputs.dir(project(":ktox-conformance").file("src/main/kotlin/conformance")).withPropertyName("conformanceCorpus")
    maxParallelForks = (findProperty("ktox.testForks") as String?)?.toInt() ?: 4
    // How many C++ compiles the conformance shards run at once (CppConformanceTest): two by default, so a shared
    // machine keeps its cores; a dedicated run raises it with -Pktox.cpp.compilers.
    systemProperty("ktox.cpp.compilers", (findProperty("ktox.cpp.compilers") as String?) ?: "2")
}

tasks.register<Exec>("docs") {
    description = "Serves the ktox-cpp documentation locally using mkdocs. Requires mkdocs to be installed."
    workingDir = projectDir
    commandLine("python3", "-m", "mkdocs", "serve")
}

gradlePlugin {
    plugins {
        create("kotlinToCpp") {
            id = "com.isycat.ktox.cpp"
            implementationClass = "com.isycat.ktox.cpp.KotlinToCppPlugin"
        }
    }
}
