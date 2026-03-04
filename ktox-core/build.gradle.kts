plugins {
    `java-library`
    kotlin("jvm")
    `maven-publish`
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":ktox-annotations"))
    // kotlin-compiler-embeddable provides the PSI / KtPsiFactory APIs used by
    // KotlinParser (and downstream tools such as ktox-lua).  The dependency is
    // scoped as `implementation` rather than `compileOnly` so that it is present
    // when ktox is consumed inside a Gradle composite build via an isolated
    // classloader (identical reasoning to the note in ktox-lua/build.gradle.kts).
    implementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.1.21")
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}
