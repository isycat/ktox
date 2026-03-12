plugins {
    kotlin("jvm") version "2.1.21" apply false
}

allprojects {
    group = "com.isycat.ktox"
    version = properties["version"] ?: "0.0.1"
}
