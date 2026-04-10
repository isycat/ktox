plugins {
    kotlin("jvm")
    id("com.isycat.ktox-panorama")
}

dependencies {
    compileOnly("com.isycat:ktox-js")
    compileOnly("com.isycat:ktox-dota-lib")
    compileOnly(project(":shared"))
}

tasks.register("printClasspath") {
    doLast {
        val t = tasks.withType<com.isycat.ktox.js.gradle.TranspileKotlinToJsTask>().named("transpileKotlinToV8Js").get()
        t.classpath.files.forEach { f ->
            println("CLASSPATH: ${f.absolutePath} (exists=${f.exists()}, isFile=${f.isFile}, isDir=${f.isDirectory})")
        }
    }
}
