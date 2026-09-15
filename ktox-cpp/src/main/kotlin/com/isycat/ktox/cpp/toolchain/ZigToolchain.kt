package com.isycat.ktox.cpp.toolchain

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.file.RelativePath
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.work.DisableCachingByDefault
import org.tukaani.xz.XZInputStream
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject

/**
 * Zig's C++ compiler, `zig c++`: a self-contained clang that carries its own libc++ and C library headers, and the
 * compiler every ktox C++ check and compile runs. Gradle supplies it. The build resolves the Zig Software Foundation's
 * official release archive for a version and this platform like any other dependency (downloaded once, cached by
 * Gradle), checks the archive against its published SHA-256 and unpacks it. Nothing is taken from the machine, and a
 * task that cannot get its compiler fails the build.
 *
 * It is one compiler on every platform, so a C++ check answers the same on Windows, Linux and macOS. The g++, clang++
 * or Visual Studio a machine happened to have did not, and a machine with none of them skipped the checks.
 */
object ZigToolchain {
    /** The Zig release ktox's C++ checks compile with: 0.16.0, published 2026-04-13. */
    const val VERSION: String = "0.16.0"

    /** Where the Zig Software Foundation publishes its release archives, one per version and platform. */
    const val DOWNLOADS_URL: String = "https://ziglang.org/download/"

    /** The coordinates the archives resolve under; the repository serves nothing else. */
    const val GROUP: String = "org.ziglang"
    const val MODULE: String = "zig"

    /** The extension (`ktoxZig { version = …; sha256 = … }`) choosing the release. */
    const val EXTENSION: String = "ktoxZig"

    /** The task unpacking the release; its [UnpackZigTask.toolchainDirectory] is where the compiler runs from. */
    const val UNPACK_TASK: String = "ktoxUnpackZig"

    private const val REPOSITORY = "ktoxZigReleases"
    private const val CONFIGURATION = "ktoxZig"

    /** [VERSION]'s archive SHA-256 for each platform, as `https://ziglang.org/download/index.json` publishes them. */
    val PINNED_SHA256: Map<String, String> =
        mapOf(
            "x86_64-windows" to "68659eb5f1e4eb1437a722f1dd889c5a322c9954607f5edcf337bc3684a75a7e",
            "aarch64-windows" to "aee38316ee4111717900f45dd3130145c39289e105541d737eb8c5ed653c78ef",
            "x86_64-linux" to "70e49664a74374b48b51e6f3fdfbf437f6395d42509050588bd49abe52ba3d00",
            "aarch64-linux" to "ea4b09bfb22ec6f6c6ceac57ab63efb6b46e17ab08d21f69f3a48b38e1534f17",
            "x86_64-macos" to "0387557ed1877bc6a2e1802c8391953baddba76081876301c522f52977b52ba7",
            "aarch64-macos" to "b23d70deaa879b5c2d486ed3316f7eaa53e84acf6fc9cc747de152450d401489",
        )

    /** This machine's release: `x86_64-windows`, `aarch64-windows`, `x86_64-linux`, `aarch64-linux`, `x86_64-macos` or `aarch64-macos`. */
    val platform: String by lazy {
        val os = System.getProperty("os.name").lowercase()
        val arch = System.getProperty("os.arch").lowercase()
        val cpu =
            when (arch) {
                "amd64", "x86_64" -> "x86_64"
                "aarch64", "arm64" -> "aarch64"
                else -> throw GradleException("ktox: Zig publishes no release for the $arch processor this build runs on")
            }
        when {
            os.startsWith("windows") -> "$cpu-windows"
            os.startsWith("mac") -> "$cpu-macos"
            os.startsWith("linux") -> "$cpu-linux"
            else -> throw GradleException("ktox: Zig publishes no release for $os, which this build runs on")
        }
    }

    private val onWindows: Boolean get() = platform.endsWith("-windows")

    /** The archive format: Windows releases are zips, the others xz-compressed tarballs. */
    val archiveExtension: String get() = if (onWindows) "zip" else "tar.xz"

    /** The compiler driver inside a release unpacked at [toolchainDir]. */
    fun executable(toolchainDir: File): File = File(toolchainDir, if (onWindows) "zig.exe" else "zig")

    /** A program the compiler links, named [name] in [directory] the way this platform names executables. */
    fun programFile(
        directory: File,
        name: String,
    ): File = File(directory, if (onWindows) "$name.exe" else name)

    /**
     * Where the compiler keeps what it builds once per target (libc++, compiler_rt, the C runtime): under the Gradle user
     * home, so every build on the machine shares it and `clean` does not throw it away.
     */
    fun cacheDirectory(
        gradleUserHome: File,
        version: String,
    ): File = File(gradleUserHome, "caches/ktox/zig/$version-$platform")

    /**
     * The SHA-256 ktox pins for [version]'s archive on this platform. Only [VERSION]'s are pinned; another release needs
     * its checksum set beside it, because an archive nothing vouches for is never unpacked.
     */
    fun pinnedSha256(version: String): String {
        if (version != VERSION) {
            throw GradleException(
                "ktox: no SHA-256 is pinned for Zig $version. Set `$EXTENSION { sha256 = \"…\" }` to the shasum " +
                    "${DOWNLOADS_URL}index.json publishes for its $platform archive.",
            )
        }
        return PINNED_SHA256.getValue(platform)
    }

    /**
     * Declares where Gradle finds Zig's releases and registers [UNPACK_TASK], which resolves the [EXTENSION]'s version
     * for this platform, checks it and unpacks it into `build/ktox/zig`. A second call answers the first's task.
     */
    fun register(project: Project): TaskProvider<UnpackZigTask> {
        if (UNPACK_TASK in project.tasks.names) return project.tasks.named(UNPACK_TASK, UnpackZigTask::class.java)
        val extension = project.extensions.create(EXTENSION, KtoxZigExtension::class.java)
        extension.version.convention(VERSION)
        project.repositories.exclusiveContent { exclusive ->
            exclusive.forRepository {
                project.repositories.ivy { repository ->
                    repository.name = REPOSITORY
                    repository.setUrl(DOWNLOADS_URL)
                    repository.patternLayout { it.artifact("[revision]/zig-[classifier]-[revision].[ext]") }
                    repository.metadataSources { it.artifact() }
                }
            }
            exclusive.filter { it.includeGroup(GROUP) }
        }
        val releases =
            project.configurations.create(CONFIGURATION) { configuration ->
                configuration.isCanBeConsumed = false
                configuration.isCanBeResolved = true
                configuration.dependencies.addLater(
                    extension.version.map { project.dependencies.create("$GROUP:$MODULE:$it:$platform@$archiveExtension") },
                )
            }
        return project.tasks.register(UNPACK_TASK, UnpackZigTask::class.java) { task ->
            task.archive.from(releases)
            task.version.convention(extension.version)
            task.sha256.convention(extension.sha256.orElse(extension.version.map { pinnedSha256(it) }))
            task.toolchainDirectory.convention(
                project.layout.buildDirectory.dir(extension.version.map { "ktox/zig/$it-$platform" }),
            )
            task.description = "Unpacks the Zig release Gradle resolved for ktox's C++ checks, after checking its SHA-256."
        }
    }
}

/** `ktoxZig { version = "…"; sha256 = "…" }`: the Zig release ktox's C++ checks compile with. */
abstract class KtoxZigExtension {
    abstract val version: Property<String>

    /** The archive's published SHA-256 for this platform. Required for any release but [ZigToolchain.VERSION]. */
    abstract val sha256: Property<String>
}

/** Checks the Zig archive Gradle resolved against its published SHA-256, then unpacks it into [toolchainDirectory]. */
@DisableCachingByDefault(because = "unpacks an archive Gradle already caches")
abstract class UnpackZigTask : DefaultTask() {
    /** The release archive Gradle resolved. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val archive: ConfigurableFileCollection

    /** The release it is. */
    @get:Input
    abstract val version: Property<String>

    /** The SHA-256 the archive must have. */
    @get:Input
    abstract val sha256: Property<String>

    /**
     * Where the release is unpacked. Internal because a release is thousands of files, which Gradle would fingerprint on
     * every build; [marker] stands for them.
     */
    @get:Internal
    abstract val toolchainDirectory: DirectoryProperty

    /** Written once the release is unpacked, so an unpack cut short is done again. */
    @get:OutputFile
    abstract val marker: RegularFileProperty

    @get:Inject
    abstract val archives: ArchiveOperations

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    init {
        marker.convention(toolchainDirectory.file(".ktox-unpacked"))
    }

    @TaskAction
    fun unpack() {
        val file = archive.singleFile
        val expected = sha256.get().lowercase()
        val actual = sha256Of(file)
        if (actual != expected) {
            throw GradleException(
                "ktox: the Zig archive ${file.name} has SHA-256 $actual, not the published $expected, so it is not unpacked",
            )
        }
        val target = toolchainDirectory.get().asFile
        val tarball = if (file.name.endsWith(".zip")) null else decompressXz(file)
        try {
            val tree = if (tarball == null) archives.zipTree(file) else archives.tarTree(tarball)
            fileSystem.sync { spec ->
                spec.from(tree) { copy ->
                    // A release archive holds one top-level `zig-<platform>-<version>/` directory, and the toolchain
                    // directory is its content.
                    copy.eachFile { details ->
                        val segments = details.relativePath.segments
                        if (segments.size < 2) {
                            details.exclude()
                        } else {
                            details.relativePath =
                                RelativePath(details.relativePath.isFile, *segments.copyOfRange(1, segments.size))
                        }
                    }
                    copy.includeEmptyDirs = false
                }
                spec.into(target)
            }
        } finally {
            tarball?.delete()
        }
        val driver = ZigToolchain.executable(target)
        if (!driver.isFile) {
            throw GradleException("ktox: the Zig archive ${file.name} has no ${driver.name} at the top of its release directory")
        }
        driver.setExecutable(true)
        marker.get().asFile.writeText("$expected\n")
    }

    private fun decompressXz(file: File): File {
        val tarball = File(temporaryDir, file.name.removeSuffix(".xz"))
        XZInputStream(file.inputStream().buffered()).use { input ->
            tarball.outputStream().buffered().use { input.copyTo(it) }
        }
        return tarball
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
