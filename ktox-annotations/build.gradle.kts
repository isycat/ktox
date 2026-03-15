group = "com.isycat"
version = properties["version"] ?: "0.0.1"

plugins {
    `java-library`
    kotlin("jvm") version "2.3.10"
    id("com.isycat.maven-central-publisher") version "1.0.0"
}

mavenCentralPublishing {
    groupId = "com.isycat"
    artifactId = "ktox-annotations"
    name = "ktox Annotations"
    description = "Annotations for Kotlin-to-X transpiler directives (NativeName, ReplaceReferencesWithLiteral, etc.)"
    url = "https://github.com/isycat/KotlinToLua"
    developerId = "isycat"
    license {
        name = "Apache-2.0"
        url = "https://github.com/isycat/KotlinToLua"
    }
}

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(21)
}
