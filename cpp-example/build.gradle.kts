plugins {
    kotlin("jvm") version "2.3.10"
    id("com.isycat.ktox.cpp")
}

repositories {
    mavenCentral()
}

kotlinToCpp {
    // Strip "com.example" from all paths so generated headers sit at the project root
    rootNamespace = "com.example"
    // Output directory for generated C++ headers (committed to source control)
    outputDirectory = layout.projectDirectory.dir("outputDir/include")
    // C++ entry point: calls com::example::main() in the generated Main.hpp
    mainFunction = "com::example::main"
}
