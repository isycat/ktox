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
        name = "AGPL-3.0-only"
        url = "https://github.com/isycat/ktox/blob/main/ktox-js/LICENSE"
    }
}

repositories {
    mavenCentral()
}

// The JS runtime tests execute emitted JS on the V8 Gradle supplies, never a node found on the machine.
apply(from = rootProject.file("gradle/ktox-v8.gradle.kts"))

dependencies {
    api(project(":ktox-core"))
    api(project(":ktox-annotations"))
    testImplementation(project(":ktox-annotations"))
    implementation(gradleApi())
    compileOnly("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
    testImplementation(kotlin("test"))
    testImplementation(project(":ktox-conformance"))
    testImplementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
}

kotlin {
    jvmToolchain(21)
}

// ktox's runtime library (ktox-runtime), transpiled to JS by this module as a ktox library and shipped in its jar: every
// JS transpile deploys it as it does any library's (KtoxKotlinRuntime.libraryRoots).
val ktoxRuntimeLibraryBuild: Configuration by configurations.creating
dependencies {
    ktoxRuntimeLibraryBuild("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
}
val ktoxRuntimeLibrary = layout.buildDirectory.dir("generated/ktox-runtime-library")
val transpileKtoxRuntimeLibrary by tasks.registering(JavaExec::class) {
    description = "Transpiles ktox's runtime library to JS, as the library every JS build deploys."
    val sources = project(":ktox-runtime").file("src/main/kotlin")
    val scratch = layout.buildDirectory.dir("tmp/ktox-runtime-library")
    inputs.dir(sources).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("runtimeLibrarySources")
    outputs.dir(ktoxRuntimeLibrary).withPropertyName("runtimeLibrary")
    classpath(
        sourceSets.main.get().output.classesDirs,
        file("src/main/resources"),
        configurations.runtimeClasspath,
        ktoxRuntimeLibraryBuild,
    )
    mainClass.set("com.isycat.ktox.js.JsRuntimeLibraryBuild")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    maxHeapSize = "2g"
    // From the build cache when its sources, the transpiler's classpath and the JVM are ones built before: a CI job or
    // a scratch worktree takes the library instead of transpiling it again. JavaExec caches only when asked, and Gradle
    // cannot fingerprint a lambda among a task's inputs, so the paths come from an object (they are no inputs: the
    // sources and the library are declared above, the scratch directory is the task's own).
    outputs.cacheIf("the runtime library is a function of its declared inputs") { true }
    argumentProviders.add(
        object : CommandLineArgumentProvider {
            override fun asArguments() =
                listOf(
                    sources.absolutePath,
                    ktoxRuntimeLibrary.get().asFile.absolutePath,
                    scratch.get().asFile.absolutePath,
                )
        },
    )
}
sourceSets.main {
    resources.srcDir(transpileKtoxRuntimeLibrary)
}

tasks.named<Test>("test") {
    dependsOn(":ktox-core:test")
    useJUnit()
    // Every transpiler test instance runs a K1 analysis (the KtoxAnalysis type oracle)
    // over the test classpath — transient but peaky.
    maxHeapSize = "3g"
    // Every file a test emits goes through its target's own loader (core's KtoxEmissionCheck; the verifier is this
    // module's test source set's): a test pinning text its target cannot load fails.
    systemProperty("ktox.verifyEmission", "true")
    // The conformance corpus (ktox-conformance): its programs are this suite's ConformanceTest, and its classes answer them.
    // The corpus the conformance tests read: ktox-conformance's, or the directory `-Dktox.conformance.corpus=<dir>` names
    // (a few programs copied there run alone; their JVM answers are still ktox-conformance's compiled classes).
    systemProperty(
        "ktox.conformance.dir",
        System.getProperty("ktox.conformance.corpus") ?: project(":ktox-conformance").file("src/main/kotlin/conformance").absolutePath,
    )
    inputs.dir(project(":ktox-conformance").file("src/main/kotlin/conformance")).withPropertyName("conformanceCorpus")
    // Forward the ktox tuning/diagnostic knobs into the test JVM, as ktox-lua's test task does.
    for (knob in listOf("ktox.timing", "ktox.parallel", "ktox.parallelAnalysis")) {
        System.getProperty(knob)?.let { systemProperty(knob, it) }
    }
    System.getProperty("ktox.jfr")?.let {
        jvmArgs("-XX:StartFlightRecording=filename=$it,settings=profile,dumponexit=true")
    }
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

// The conformance corpus in shards over four test JVMs, and its unexecuted ledger checked across them.
extra["ktoxConformanceLanguage"] = "js"
apply(from = rootProject.file("gradle/ktox-conformance-ledger.gradle.kts"))
