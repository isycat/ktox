package com.isycat.ktox.js.engine

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.Property
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * V8's own command-line runner: the JS engine every ktox JS check runs emitted JS on. Gradle supplies it. The build
 * resolves Google's official V8 build for a version and this platform like any other dependency (downloaded once,
 * cached by Gradle) and unpacks it; nothing is taken from the machine, and a check that cannot get its engine fails
 * the build.
 *
 * The version is Panorama's. Valve's games ship their own V8 (`game/bin/win64/v8.dll`), and a check on a newer engine
 * passes code the game cannot run: the system node these checks used to find was V8 12.4, the game's is 11.9.
 */
object V8Engine {
    /** The V8 Valve's Panorama runs: 11.9.169.6 in `game/bin/win64/v8.dll`. A game's plugin sets the installed one. */
    const val PANORAMA_VERSION: String = "11.9.169"

    /** Where Google publishes V8's official builds, one archive per version and platform. */
    const val BUILDS_URL: String = "https://storage.googleapis.com/chromium-v8/official/canary/"

    /** The coordinates the builds resolve under; the repository serves nothing else. */
    const val GROUP: String = "com.google.v8"
    const val MODULE: String = "d8"

    /** The extension (`ktoxV8 { version = … }`) choosing the build. */
    const val EXTENSION: String = "ktoxV8"

    /** The task unpacking the build; its output directory is the engine directory [run] takes. */
    const val UNPACK_TASK: String = "ktoxUnpackV8"

    private const val REPOSITORY = "ktoxV8Builds"
    private const val CONFIGURATION = "ktoxV8"

    /** This machine's build: `win64`, `linux64`, `mac64` or `mac-arm64`. */
    val platform: String by lazy {
        val os = System.getProperty("os.name").lowercase()
        val arch = System.getProperty("os.arch").lowercase()
        when {
            os.startsWith("windows") -> "win64"
            os.startsWith("mac") -> if (arch == "aarch64" || arch == "arm64") "mac-arm64" else "mac64"
            else -> "linux64"
        }
    }

    /** The runner inside an unpacked build. */
    fun executable(engineDir: File): File = File(engineDir, if (platform == "win64") "d8.exe" else "d8")

    /**
     * Declares where Gradle finds V8's builds and registers [UNPACK_TASK], which resolves the [EXTENSION]'s version
     * for this platform and unpacks it into `build/ktox/v8`. Every ktox plugin applied to a project shares the one
     * engine, so a second call answers the first's task.
     */
    fun register(project: Project): TaskProvider<UnpackV8Task> {
        if (UNPACK_TASK in project.tasks.names) return project.tasks.named(UNPACK_TASK, UnpackV8Task::class.java)
        val extension = project.extensions.create(EXTENSION, KtoxV8Extension::class.java)
        extension.version.convention(PANORAMA_VERSION)
        project.repositories.exclusiveContent { exclusive ->
            exclusive.forRepository {
                project.repositories.ivy { repository ->
                    repository.name = REPOSITORY
                    repository.setUrl(BUILDS_URL)
                    repository.patternLayout { it.artifact("v8-[classifier]-rel-[revision].[ext]") }
                    repository.metadataSources { it.artifact() }
                }
            }
            exclusive.filter { it.includeGroup(GROUP) }
        }
        val builds =
            project.configurations.create(CONFIGURATION) { configuration ->
                configuration.isCanBeConsumed = false
                configuration.isCanBeResolved = true
                configuration.isVisible = false
                configuration.dependencies.addLater(
                    extension.version.map { project.dependencies.create("$GROUP:$MODULE:$it:$platform@zip") },
                )
            }
        return project.tasks.register(UNPACK_TASK, UnpackV8Task::class.java) { task ->
            task.build.from(builds)
            task.engineDirectory.convention(
                project.layout.buildDirectory.dir(extension.version.map { "ktox/v8/$it-$platform" }),
            )
            task.description = "Unpacks the V8 build Gradle resolved for ktox's JS checks."
        }
    }

    /** What the runner did: its exit code and everything it printed. */
    data class Result(
        val exitCode: Int,
        val output: String,
        val timedOut: Boolean,
    ) {
        val ok: Boolean get() = !timedOut && exitCode == 0
    }

    /**
     * Runs the runner in [engineDir] with [arguments] (flags and script files, then the scripts' own arguments after
     * `--`) and answers what it did. A run past [timeoutSeconds] is ended and answers [Result.timedOut].
     */
    fun run(
        engineDir: File,
        arguments: List<String>,
        timeoutSeconds: Long = 120,
    ): Result {
        val runner = executable(engineDir)
        check(runner.isFile) { "ktox: no V8 runner at $runner; the $UNPACK_TASK task supplies it" }
        val process = ProcessBuilder(listOf(runner.absolutePath) + arguments).redirectErrorStream(true).start()
        val output = StringBuilder()
        // Read on its own thread: a script that spins never closes its output, and the timeout has to fire regardless.
        val reader =
            Thread { process.inputStream.bufferedReader().use { output.append(it.readText()) } }
                .apply {
                    isDaemon = true
                    start()
                }
        val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) process.destroyForcibly()
        reader.join(5_000)
        return Result(if (finished) process.exitValue() else -1, output.toString(), timedOut = !finished)
    }
}

/** `ktoxV8 { version = "…" }`: the V8 build ktox's JS checks run on. A game's plugin sets it from the installed game. */
abstract class KtoxV8Extension {
    abstract val version: Property<String>
}

/** Unpacks the V8 build Gradle resolved into [engineDirectory], the directory [V8Engine.run] takes. */
@DisableCachingByDefault(because = "unpacks an archive Gradle already caches")
abstract class UnpackV8Task : DefaultTask() {
    /** The build archive Gradle resolved. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val build: ConfigurableFileCollection

    /** Where it is unpacked. */
    @get:OutputDirectory
    abstract val engineDirectory: DirectoryProperty

    @get:Inject
    abstract val archives: ArchiveOperations

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun unpack() {
        val archive = build.singleFile
        fileSystem.sync {
            it.from(archives.zipTree(archive))
            it.into(engineDirectory)
        }
        V8Engine.executable(engineDirectory.get().asFile).setExecutable(true)
    }
}
