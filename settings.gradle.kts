rootProject.name = "ktox"

include("ktox-core")
include("ktox-lua")
include("ktox-cpp")
include("ktox-annotations")

// Include the example projects as composite builds so that IDEs (IntelliJ IDEA)
// automatically discover them as modules when the root project is opened.
// Each example resolves its ktox plugin via the shared build-logic/ build
// (see build-logic/settings.gradle.kts), so both can coexist in the same
// composite without back-reference conflicts.
includeBuild("example")
includeBuild("cpp-example")
