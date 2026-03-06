plugins {
    kotlin("jvm")
    `java-gradle-plugin`
    `maven-publish`
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":ktox-core"))
    implementation(project(":ktox-annotations"))
    implementation(gradleApi())
    implementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.1.21")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.1.21")
}

kotlin {
    jvmToolchain(21)
}

tasks.named("test") {
    dependsOn(":ktox-core:test")
}

gradlePlugin {
    plugins {
        create("kotlinToCpp") {
            id = "com.isycat.ktox.cpp"
            implementationClass = "com.isycat.ktox.cpp.KotlinToCppPlugin"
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
