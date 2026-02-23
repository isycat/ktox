plugins {
    kotlin("jvm")
    `java-gradle-plugin`
    `maven-publish`
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":ktox"))
    implementation(gradleApi())
    implementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.1.21")
    implementation("org.luaj:luaj-jse:3.0.1")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.1.21")
}

kotlin {
    jvmToolchain(21)
}

gradlePlugin {
    plugins {
        create("kotlinToLua") {
            id = "com.isycat.ktox.lua"
            implementationClass = "com.isycat.ktox.lua.KotlinToLuaPlugin"
        }
    }
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}
