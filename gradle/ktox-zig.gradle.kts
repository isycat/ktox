// The compiler ktox's C++ tests compile and run emitted C++ with: the Zig Software Foundation's official release at the
// version com.isycat.ktox.cpp.toolchain.ZigToolchain pins, resolved by Gradle like any dependency (downloaded once,
// cached), checked against its published SHA-256 and unpacked for the test JVM, which finds it through `ktox.zig.dir`.
// Nothing is taken from the machine. The test JVM also gets the version and checksum pinned here, and ZigToolchainTest
// fails when they drift from ZigToolchain's.
//
// Applied by ktox-cpp: `apply(from = rootProject.file("gradle/ktox-zig.gradle.kts"))`.

import org.gradle.api.file.RelativePath
import org.tukaani.xz.XZInputStream
import java.security.MessageDigest
import javax.inject.Inject

buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        // Linux and macOS releases are xz-compressed tarballs, which Gradle's archive support does not decompress.
        classpath("org.tukaani:xz:1.10")
    }
}

val ktoxZigVersion = "0.16.0"

val ktoxZigPlatform: String =
    System.getProperty("os.name").lowercase().let { os ->
        val cpu =
            when (val arch = System.getProperty("os.arch").lowercase()) {
                "amd64", "x86_64" -> "x86_64"
                "aarch64", "arm64" -> "aarch64"
                else -> throw GradleException("Zig publishes no release for the $arch processor this build runs on")
            }
        when {
            os.startsWith("windows") -> "$cpu-windows"
            os.startsWith("mac") -> "$cpu-macos"
            os.startsWith("linux") -> "$cpu-linux"
            else -> throw GradleException("Zig publishes no release for $os, which this build runs on")
        }
    }

// Each archive's SHA-256, as https://ziglang.org/download/index.json publishes them.
val ktoxZigSha256: String =
    mapOf(
        "x86_64-windows" to "68659eb5f1e4eb1437a722f1dd889c5a322c9954607f5edcf337bc3684a75a7e",
        "aarch64-windows" to "aee38316ee4111717900f45dd3130145c39289e105541d737eb8c5ed653c78ef",
        "x86_64-linux" to "70e49664a74374b48b51e6f3fdfbf437f6395d42509050588bd49abe52ba3d00",
        "aarch64-linux" to "ea4b09bfb22ec6f6c6ceac57ab63efb6b46e17ab08d21f69f3a48b38e1534f17",
        "x86_64-macos" to "0387557ed1877bc6a2e1802c8391953baddba76081876301c522f52977b52ba7",
        "aarch64-macos" to "b23d70deaa879b5c2d486ed3316f7eaa53e84acf6fc9cc747de152450d401489",
    ).getValue(ktoxZigPlatform)

val ktoxZigArchiveExtension = if (ktoxZigPlatform.endsWith("-windows")) "zip" else "tar.xz"

repositories {
    exclusiveContent {
        forRepository {
            ivy("https://ziglang.org/download/") {
                name = "ktoxZigReleases"
                patternLayout { artifact("[revision]/zig-[classifier]-[revision].[ext]") }
                metadataSources { artifact() }
            }
        }
        filter { includeGroup("org.ziglang") }
    }
}

val ktoxZigReleases: Configuration =
    configurations.create("ktoxZig") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }

dependencies.add(ktoxZigReleases.name, "org.ziglang:zig:$ktoxZigVersion:$ktoxZigPlatform@$ktoxZigArchiveExtension")

// The release, unpacked ONCE per Gradle user home: every checkout and scratch worktree shares it (an unpack into each
// build directory took 18 s and 300 MB per worktree, every edge).
val ktoxZigDir: Provider<Directory> =
    objects.directoryProperty().apply { set(gradle.gradleUserHomeDir.resolve("caches/ktox/zig-toolchain/$ktoxZigVersion-$ktoxZigPlatform")) }

// What the compiler builds once per target (libc++, compiler_rt), shared by every build under this Gradle user home.
val ktoxZigCache: File = gradle.gradleUserHomeDir.resolve("caches/ktox/zig/$ktoxZigVersion-$ktoxZigPlatform")

/** Checks the resolved archive's SHA-256, then unpacks the release without its top-level directory. */
abstract class UnpackKtoxZig : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val archive: ConfigurableFileCollection

    @get:Input
    abstract val sha256: Property<String>

    // Internal: a release is thousands of files, which Gradle would fingerprint on every build. The marker stands for them.
    @get:Internal
    abstract val toolchainDirectory: DirectoryProperty

    @get:OutputFile
    abstract val marker: RegularFileProperty

    @get:Inject
    abstract val archives: ArchiveOperations

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun unpack() {
        val file = archive.singleFile
        // Already there, from another checkout (the shared directory's marker holds the SHA-256 it was unpacked from).
        val target = toolchainDirectory.get().asFile
        val markerFile = marker.get().asFile
        if (markerFile.isFile && markerFile.readText().trim() == sha256.get() &&
            listOf("zig.exe", "zig").any { File(target, it).isFile }
        ) {
            return
        }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != sha256.get()) {
            throw GradleException("the Zig archive ${file.name} has SHA-256 $actual, not the published ${sha256.get()}, so it is not unpacked")
        }
        val tarball =
            if (file.name.endsWith(".zip")) {
                null
            } else {
                File(temporaryDir, file.name.removeSuffix(".xz")).also { tar ->
                    XZInputStream(file.inputStream().buffered()).use { input -> tar.outputStream().buffered().use { input.copyTo(it) } }
                }
            }
        try {
            fileSystem.sync {
                from(if (tarball == null) archives.zipTree(file) else archives.tarTree(tarball)) {
                    eachFile {
                        val segments = relativePath.segments
                        if (segments.size < 2) {
                            exclude()
                        } else {
                            relativePath = RelativePath(relativePath.isFile, *segments.copyOfRange(1, segments.size))
                        }
                    }
                    includeEmptyDirs = false
                }
                into(target)
            }
        } finally {
            tarball?.delete()
        }
        val driver = listOf("zig.exe", "zig").map { File(target, it) }.firstOrNull { it.isFile }
            ?: throw GradleException("the Zig archive ${file.name} has no zig driver at the top of its release directory")
        driver.setExecutable(true)
        marker.get().asFile.writeText("${sha256.get()}\n")
    }
}

val unpackKtoxZig =
    tasks.register<UnpackKtoxZig>("unpackKtoxZig") {
        description = "Unpacks the Zig release Gradle resolved for the C++ tests, after checking its published SHA-256."
        archive.from(ktoxZigReleases)
        sha256.set(ktoxZigSha256)
        toolchainDirectory.set(ktoxZigDir)
        marker.set(ktoxZigDir.map { it.file(".ktox-unpacked") })
    }

// The shared cache holds what zig builds once per target - libc++, compiler_rt and the C runtime for each set of flags, a
// few hundred megabytes - and nothing a test compiles: each compile keeps its own work in a temporary cache it deletes
// (CppOutputChecker). After every test task, a test compile left in the shared cache, or a shared cache past its cap,
// fails the build: 314 GB of compiled tests once piled up there, and nothing said so.
// `-Pktox.zig.cacheCapMb=<n>` sets another cap, which is how the check itself is tried.
val ktoxZigCacheCapBytes: Long = ((findProperty("ktox.zig.cacheCapMb") as String?)?.toLong() ?: 4096L) shl 20

// What C++ tests compiled and ran to, kept by everything that decides it (ktox-cpp's CppRunCache): a few kilobytes an
// answer, held by the tests to their cap, the oldest dropped first. `-Pktox.cpp.resultsCapMb=<n>` sets another cap.
val ktoxCppResults: File = gradle.gradleUserHomeDir.resolve("caches/ktox/cpp-results/$ktoxZigVersion-$ktoxZigPlatform")
val ktoxCppResultsCapMb: Long = (findProperty("ktox.cpp.resultsCapMb") as String?)?.toLong() ?: 256L
val ktoxZigBuildStart: Long = System.currentTimeMillis()
// A compile records, in the shared cache's manifests (h/), every source it read. A test's sources live in the
// temporary directories its JVM makes (ktox-cpp-*, under the task's test-scratch); zig's own builds read its lib
// directory (libc\mingw\..., libcxx\...). Their objects' NAMES tell nothing apart: a run that rebuilt the MinGW
// runtime after the cache lost it left WspiapiLoad.obj and its kin, which the name test took for leaked tests.
val ktoxZigTestSource = Regex("""ktox-(cpp|zig|lua|js)-|test-scratch""")

val checkKtoxZigCache =
    tasks.register("checkKtoxZigCache") {
        description = "Fails when a test run left a compiled test in the shared zig cache, or the cache outgrew its cap."
        doLast {
            val manifests = ktoxZigCache.resolve("h")
            val leaked =
                (manifests.listFiles() ?: emptyArray()).filter { manifest ->
                    manifest.isFile && manifest.lastModified() >= ktoxZigBuildStart &&
                        manifest.useLines { lines -> lines.any { ktoxZigTestSource.containsMatchIn(it) } }
                }
            if (leaked.isNotEmpty()) {
                val named =
                    leaked.take(3).joinToString { manifest ->
                        manifest.useLines { lines -> lines.first { ktoxZigTestSource.containsMatchIn(it) } }.substringAfterLast(' ')
                    }
                throw GradleException(
                    "this build left ${leaked.size} compile(s) of a test's sources in the shared zig cache $manifests ($named): " +
                        "a compile ran without its own temporary cache",
                )
            }
            fun sizeOf(file: File): Long = file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            // The size walks (tens of thousands of files, 30 s a build) run at most once an hour per directory: a stamp
            // in each holds the last walk's time. `-Pktox.zig.checkNow` walks regardless.
            val checkNow = findProperty("ktox.zig.checkNow") != null
            fun walkDue(dir: File): Boolean {
                val stamp = dir.resolve(".ktox-size-checked")
                val due = checkNow || !stamp.isFile || stamp.lastModified() < ktoxZigBuildStart - 60L * 60L * 1000L
                if (due) {
                    dir.mkdirs()
                    stamp.writeText("${ktoxZigBuildStart}\n")
                }
                return due
            }
            val answers = if (walkDue(ktoxCppResults)) sizeOf(ktoxCppResults) else 0L
            if (answers > (ktoxCppResultsCapMb shl 20)) {
                throw GradleException(
                    "the C++ test answers $ktoxCppResults hold ${answers shr 20} MB, past their cap of $ktoxCppResultsCapMb MB: " +
                        "the tests prune to it when they start, so something kept writing past it",
                )
            }
            val size = if (walkDue(ktoxZigCache)) sizeOf(ktoxZigCache) else 0L
            if (size > ktoxZigCacheCapBytes) {
                val parts = (ktoxZigCache.listFiles() ?: emptyArray()).joinToString { "${it.name} ${sizeOf(it) shr 20} MB" }
                throw GradleException(
                    "the shared zig cache $ktoxZigCache holds ${size shr 20} MB, past its cap of ${ktoxZigCacheCapBytes shr 20} MB " +
                        "($parts): find what is growing before raising the cap",
                )
            }
        }
    }

tasks.withType<Test>().configureEach {
    finalizedBy(checkKtoxZigCache)
    dependsOn(unpackKtoxZig)
    systemProperty("ktox.zig.dir", ktoxZigDir.get().asFile.absolutePath)
    systemProperty("ktox.zig.cache", ktoxZigCache.absolutePath)
    systemProperty("ktox.zig.version", ktoxZigVersion)
    systemProperty("ktox.zig.sha256", ktoxZigSha256)
    systemProperty("ktox.cpp.results", ktoxCppResults.absolutePath)
    systemProperty("ktox.cpp.resultsCapMb", ktoxCppResultsCapMb.toString())
}
