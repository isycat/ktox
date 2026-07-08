plugins {
    kotlin("jvm") version "2.3.10" apply false
    id("com.isycat.maven-central-publisher") version "1.0.0" apply false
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
