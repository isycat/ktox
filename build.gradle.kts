plugins {
    kotlin("jvm") version "2.3.10" apply false
    id("com.isycat.maven-central-publisher") version "1.0.0" apply false
}

allprojects {
    group = "com.isycat"
    version = properties["version"] ?: "0.0.1"
}

tasks.register<Exec>("docs") {
    description = "Serves the ktox documentation locally using mkdocs. Requires mkdocs to be installed."
    workingDir = projectDir
    commandLine("python3", "-m", "mkdocs", "serve")
}
