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
        name = "AGPL-3.0-only"
        url = "https://github.com/isycat/ktox/blob/main/ktox-lua/LICENSE"
    }
}

repositories {
    mavenCentral()
}

dependencies {
    api(project(":ktox-core"))
    api(project(":ktox-annotations"))
    testImplementation(project(":ktox-annotations"))
    implementation(gradleApi())
    compileOnly("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
    implementation("org.luaj:luaj-jse:3.0.1")
    testImplementation(kotlin("test"))
    testImplementation(project(":ktox-conformance"))
    // The emission check loads every emitted file in LuaJIT 2.1 (the VM Dota runs) or Lua 5.3, per the target's dialect.
    testImplementation("party.iroiro.luajava:luajit:4.1.0")
    testRuntimeOnly("party.iroiro.luajava:luajit-platform:4.1.0:natives-desktop")
    testImplementation("party.iroiro.luajava:lua53:4.1.0")
    testRuntimeOnly("party.iroiro.luajava:lua53-platform:4.1.0:natives-desktop")
    testImplementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
}

kotlin {
    jvmToolchain(21)
}

// ktox's runtime library (ktox-runtime), transpiled to lua by this module as a ktox library and shipped in its jar: every
// lua transpile deploys it and requires from it as it does any library's (KtoxKotlinRuntime.libraryRoots).
val ktoxRuntimeLibraryBuild: Configuration by configurations.creating
dependencies {
    ktoxRuntimeLibraryBuild("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.10")
}
val ktoxRuntimeLibrary = layout.buildDirectory.dir("generated/ktox-runtime-library")
val transpileKtoxRuntimeLibrary by tasks.registering(JavaExec::class) {
    description = "Transpiles ktox's runtime library to lua, as the library every lua build deploys."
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
    mainClass.set("com.isycat.ktox.lua.LuaRuntimeLibraryBuild")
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
    // CI's console otherwise reduces a failure to "AssertionError at line N" — useless
    // for environment-specific failures that don't reproduce locally.
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = true
    }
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
    // Forward the ktox tuning/diagnostic knobs into the test JVM (throughput guard runs).
    for (knob in listOf("ktox.timing", "ktox.parallel", "ktox.parallelAnalysis")) {
        System.getProperty(knob)?.let { systemProperty(knob, it) }
    }
    // `-Dktox.jfr=/path/out.jfr` profiles the test JVM (throughput/emission hot spots).
    System.getProperty("ktox.jfr")?.let {
        jvmArgs("-XX:StartFlightRecording=filename=$it,settings=profile,dumponexit=true")
    }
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
    }
}

// The conformance corpus in shards over four test JVMs, and its unexecuted ledger checked across them.
extra["ktoxConformanceLanguage"] = "lua"
apply(from = rootProject.file("gradle/ktox-conformance-ledger.gradle.kts"))
