plugins {
    kotlin("jvm") version "2.3.10" apply false
    id("com.isycat.maven-central-publisher") version "1.0.0" apply false
}

allprojects {
    group = "com.isycat"
    // Release version for the ktox core suite: 0.4.EVEN (the dota track uses 0.4.ODD). Dev builds pass
    // -Pversion=local-0.3.8.<n> to publish a cache-busting local build to Maven Local.
    version = properties["version"] ?: "0.4.0"
}

tasks.register<Exec>("docs") {
    description = "Serves the ktox documentation locally using mkdocs. Requires mkdocs to be installed."
    workingDir = projectDir
    commandLine("python3", "-m", "mkdocs", "serve")
}
