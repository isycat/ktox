plugins {
    kotlin("jvm") version "2.3.10" apply false
    id("com.isycat.maven-central-publisher") version "1.0.0" apply false
}

subprojects {
    // Every test JVM's temporary directory is the task's own, under the build directory, wiped before the task and
    // deleted after it. The suites make a temporary directory per test and never deleted them; %TEMP% on this machine
    // held 379,603 `ktox-*` directories after a few days of builds, and every temporary file and every V8 or LuaJIT the
    // emission checks spawn crawled through it (a JS suite of 20 minutes took 80).
    tasks.withType<Test>().configureEach {
        // Never from the build cache (org.gradle.caching, gradle.properties): a test task's outputs are its results, and
        // an edge executes its tests, whatever an identical checkout answered before.
        outputs.cacheIf { false }
        val scratch = layout.buildDirectory.dir("tmp/test-scratch/$name").get().asFile
        systemProperty("java.io.tmpdir", scratch.absolutePath)
        // One compiler environment alive for the test JVM's life, so parser after parser does not build it again
        // (KotlinParser.KEEP_ENVIRONMENT): half of a small test's time.
        systemProperty("ktox.keepAnalysisEnvironment", "true")
        doFirst {
            scratch.deleteRecursively()
            scratch.mkdirs()
        }
        doLast { scratch.deleteRecursively() }
    }
}

// repo.isycat.com, home of every ktox package (CI builds that need them, ktox-dota's, download them there), beside
// Maven Central for releases:
// .github/workflows/publish-isycat.yml publishes there. Authenticated with ISYCAT_REPO_MASTER_TOKEN as a bearer header,
// like the other com.isycat libraries. `isycat` is the public endpoint, `isycatPrivate` the one only the token reads.
subprojects {
    plugins.withId("maven-publish") {
        configure<PublishingExtension> {
            repositories {
                fun isycat(id: String, address: String) =
                    maven {
                        name = id
                        url = uri(address)
                        credentials(HttpHeaderCredentials::class) {
                            name = "Authorization"
                            value = "Bearer " + (System.getenv("ISYCAT_REPO_MASTER_TOKEN") ?: "")
                        }
                        authentication { create<HttpHeaderAuthentication>("header") }
                    }
                isycat("isycat", "https://repo.isycat.com")
                isycat("isycatPrivate", "https://repo.isycat.com/private")
            }
        }
    }
}

allprojects {
    group = "com.isycat"
    // No -Pversion → a SNAPSHOT, never a release-looking version. The core suite releases as 0.4.EVEN
    // (downstream consumer tracks use 0.4.ODD — parity kept even in the snapshot fallbacks: core .2, consumers .1).
    // Dev builds pass -Pversion=local-0.3.8.<n> to publish a cache-busting local build to Maven Local.
    version = properties["version"] ?: "0.0.1-SNAPSHOT"
}

tasks.register<Exec>("docs") {
    description = "Serves the ktox documentation locally using mkdocs. Requires mkdocs to be installed."
    workingDir = projectDir
    commandLine("python3", "-m", "mkdocs", "serve")
}
