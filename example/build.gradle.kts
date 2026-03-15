plugins {
    kotlin("jvm") version "2.3.10"
    id("com.isycat.ktox.lua")
}

repositories {
    mavenCentral()
}

dependencies {
    // Make @CallConstructorClass and other ktox-lua annotations available at compile time.
    // In a composite build (includeBuild "..") this resolves to the local ktox-lua project.
    compileOnly("com.isycat:ktox-lua:0.0.1")
}

kotlinToLua {
    // Strip "com.example" from all paths so generated Lua sits at the project root
    rootNamespace = "com.example"
    // Entry point executed by `./gradlew runLua`
    luaEntryPoint = "Main.lua"
    // Output directory for generated Lua (committed to source control)
    outputDirectory = layout.projectDirectory.dir("outputDir/vscripts")
}
