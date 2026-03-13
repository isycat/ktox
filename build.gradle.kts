plugins {
    kotlin("jvm") version "2.1.21" apply false
    id("com.isycat.maven-central-publisher") version "1.0.0" apply false
}

allprojects {
    group = "com.isycat"
    version = properties["version"] ?: "0.0.1"
}
