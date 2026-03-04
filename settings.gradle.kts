rootProject.name = "ktox"

include("ktox-core")
include("ktox-lua")
include("ktox-cpp")
include("ktox-annotations")

// Include the example project as a composite build so that IDEs (IntelliJ IDEA)
// automatically discover it as a module when the root project is opened.
// The example's own settings.gradle.kts keeps includeBuild("..") for standalone
// CLI use; Gradle 8 silently ignores the back-reference when running from here.
includeBuild("example")
