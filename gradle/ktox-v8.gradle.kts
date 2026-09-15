// The V8 ktox's JS runtime tests execute emitted JS on: Google's official build at the version Valve's Panorama runs,
// resolved by Gradle like any dependency (downloaded once, cached) and unpacked for the test JVM, which finds it
// through `ktox.v8.dir`. Nothing is taken from the machine. The repository and coordinates are those of
// com.isycat.ktox.js.engine.V8Engine, which supplies the same engine to consumers' builds.
//
// Applied by ktox-js and ktox-panorama: `apply(from = rootProject.file("gradle/ktox-v8.gradle.kts"))`.

val ktoxV8Version = "11.9.169"

val ktoxV8Platform: String =
    System.getProperty("os.name").lowercase().let { os ->
        val arm = System.getProperty("os.arch").lowercase().let { it == "aarch64" || it == "arm64" }
        when {
            os.startsWith("windows") -> "win64"
            os.startsWith("mac") -> if (arm) "mac-arm64" else "mac64"
            else -> "linux64"
        }
    }

repositories {
    exclusiveContent {
        forRepository {
            ivy("https://storage.googleapis.com/chromium-v8/official/canary/") {
                name = "ktoxV8Builds"
                patternLayout { artifact("v8-[classifier]-rel-[revision].[ext]") }
                metadataSources { artifact() }
            }
        }
        filter { includeGroup("com.google.v8") }
    }
}

val ktoxV8Builds: Configuration =
    configurations.create("ktoxV8") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }

dependencies.add(ktoxV8Builds.name, "com.google.v8:d8:$ktoxV8Version:$ktoxV8Platform@zip")

val ktoxV8Dir: Provider<Directory> = layout.buildDirectory.dir("ktox/v8/$ktoxV8Version-$ktoxV8Platform")

val unpackKtoxV8 =
    tasks.register<Sync>("unpackKtoxV8") {
        description = "Unpacks the V8 build Gradle resolved for the JS runtime tests."
        from({ zipTree(ktoxV8Builds.singleFile) })
        into(ktoxV8Dir)
        doLast { destinationDir.resolve(if (ktoxV8Platform == "win64") "d8.exe" else "d8").setExecutable(true) }
    }

tasks.withType<Test>().configureEach {
    dependsOn(unpackKtoxV8)
    systemProperty("ktox.v8.dir", ktoxV8Dir.get().asFile.absolutePath)
}
