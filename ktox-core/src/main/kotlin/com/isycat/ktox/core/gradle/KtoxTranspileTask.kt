package com.isycat.ktox.core.gradle

import com.isycat.ktox.core.LanguageType
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.ChangeType
import org.gradle.work.Incremental
import org.gradle.work.InputChanges
import org.gradle.workers.WorkQueue
import org.gradle.workers.WorkerExecutor
import java.io.File
import javax.inject.Inject

/**
 * Abstract base class for all ktox transpilation tasks.
 *
 * Each concrete language task (Lua, JS, C++) overrides [submitWork] to enqueue
 * its language-specific [org.gradle.workers.WorkAction] on the supplied
 * [WorkQueue].  All PSI-based transpilation runs inside that work action, which
 * executes in a Gradle classloader-isolated worker whose classpath includes
 * both the ktox plugin JARs and `kotlin-compiler-embeddable`.  This keeps KCE
 * off the plugin's own build classpath and silences the KGP duplicate-artifact
 * warning.
 */
abstract class KtoxTranspileTask : DefaultTask() {
    @get:Incremental
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDirectories: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classpath: ConfigurableFileCollection

    /**
     * Kotlin source directories of LOCAL PROJECT DEPENDENCIES (e.g. a `:shared` module),
     * fed into symbol RESOLUTION only — the files are parsed for receiver typing and
     * @NativeName/accessor decisions but never transpiled or swept by this task. Without
     * this, cross-module symbols resolve only through the dependency's compiled jar,
     * losing source-level knowledge (plain wire properties borrowed engine accessors —
     * pocket2 KTOX-ISSUES #49 family).
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val resolutionSources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    /**
     * Directory where the auto-generated library descriptor and bundled
     * target-language sources are written.  Wired into the JAR's resource set
     * by [KtoxPluginSupport.wireKtoxLibraryResources].
     *
     * Defaults to `build/generated/<languageId>-library-resources`.
     */
    @get:OutputDirectory
    abstract val libraryResourcesDirectory: DirectoryProperty

    @get:Input
    abstract val rootNamespace: Property<String>

    /**
     * Optional package prefix filter.  When non-empty, only source files whose
     * declared package starts with one of the listed prefixes are transpiled.
     * An empty list means "transpile everything."
     *
     * Setting this is most useful for multi-module projects where a single source
     * set contains files for multiple output libraries and you only want to
     * transpile one slice at a time.
     */
    @get:Input
    abstract val includePackages: ListProperty<String>

    /**
     * When `true`, the language runtime support file (`ktox-lib.<ext>`) is copied
     * into [outputDirectory] alongside the generated output files.  Set to `false`
     * only when you manage the runtime file manually (rare).
     *
     * For languages that ship no runtime file (e.g. JS), this defaults to `false`
     * and is silently a no-op.
     */
    @get:Input
    abstract val copyKtoxLib: Property<Boolean>

    /**
     * When `true`, every transpiled source file is automatically registered as a
     * library source in the output JAR descriptor — identical to annotating every
     * file with `@KtoxLibrarySource` in auto-transpile mode, but without requiring
     * any per-file annotations.
     *
     * Set by [com.isycat.ktox.shared.KtoxSharedPlugin] for shared multi-language
     * modules.  Defaults to `false`.
     */
    @get:Input
    abstract val treatAllAsLibrarySource: Property<Boolean>

    /**
     * When `true` (the default), any unsupported Kotlin construct encountered during
     * transpilation throws a [com.isycat.ktox.core.KtoxUnsupportedException] with a clear
     * error message, failing the build immediately.
     *
     * Set to `false` to restore the legacy behaviour where unsupported constructs produce
     * comment placeholders or runtime-error calls in the generated output instead of aborting.
     *
     * ```kotlin
     * kotlinToLua {         // or kotlinToJs / kotlinToCpp
     *     failOnUnsupported.set(false)
     * }
     * ```
     */
    @get:Input
    abstract val failOnUnsupported: Property<Boolean>

    /**
     * Output-relative paths (forward slashes) the ORPHAN SWEEP must never delete — files
     * other tooling legitimately generates into the output directory (e.g. a plugin's
     * generated entry-point script). Everything else with the output extension that no
     * current source, library, or runtime lib accounts for is pruned on every run.
     */
    @get:org.gradle.api.tasks.Input
    abstract val preserveOutputs: org.gradle.api.provider.SetProperty<String>

    /** Language type constant for this transpiler, e.g. `LanguageType.LUA`. */
    @get:Internal
    abstract val languageType: LanguageType

    /** File extension produced by this transpiler, e.g. `"lua"`, `"js"`, `"hpp"`. */
    @get:Internal
    abstract val outputFileExtension: String

    /**
     * Classpath used by the classloader-isolated worker.  Must contain the
     * plugin's own JARs (to load the [WorkAction][org.gradle.workers.WorkAction] class) plus
     * `kotlin-compiler-embeddable` (for PSI at runtime).
     *
     * Populated by each language plugin's [org.gradle.api.Plugin.apply] via
     * [KtoxPluginSupport.wireWorkerClasspath].
     */
    @get:Classpath
    abstract val workerClasspath: ConfigurableFileCollection

    @get:Inject
    abstract val workerExecutor: WorkerExecutor

    // ── Entry point ──────────────────────────────────────────────────────────

    @TaskAction
    fun execute(inputChanges: InputChanges) {
        val allSourceFiles =
            sourceDirectories.asFileTree
                .matching { it.include("**/*.kt") }
                .files

        val changedFiles: Set<File> =
            if (inputChanges.isIncremental) {
                inputChanges
                    .getFileChanges(sourceDirectories)
                    .filter { it.changeType != ChangeType.REMOVED && it.file.extension == "kt" }
                    .map { it.file }
                    .toSet()
            } else {
                emptySet()
            }

        val removedFiles: Set<File> =
            if (inputChanges.isIncremental) {
                inputChanges
                    .getFileChanges(sourceDirectories)
                    .filter { it.changeType == ChangeType.REMOVED && it.file.extension == "kt" }
                    .map { it.file }
                    .toSet()
            } else {
                emptySet()
            }

        val workQueue =
            workerExecutor.classLoaderIsolation { spec ->
                spec.classpath.from(workerClasspath)
            }

        submitWork(workQueue, allSourceFiles, changedFiles, removedFiles, inputChanges.isIncremental)

        workQueue.await()
    }

    /**
     * Language-specific hook: enqueue the concrete [org.gradle.workers.WorkAction] on [workQueue].
     *
     * Implementations should call `workQueue.submit(ConcreteWorkAction::class.java) { params -> … }`
     * and populate all parameters from the remaining arguments.
     */
    protected abstract fun submitWork(
        workQueue: WorkQueue,
        allSourceFiles: Set<File>,
        changedFiles: Set<File>,
        removedFiles: Set<File>,
        incremental: Boolean,
    )

    // ── Shared utilities ──────────────────────────────────────────────────────

    companion object {
        /**
         * Resolve the path of [file] relative to one of the given [sourceDirs],
         * then strip the [rootNamespace] directory prefix from the front.
         *
         * Uses [File.invariantSeparatorsPath] so the result always uses `/` as the
         * separator regardless of the host OS.  Falls back to [File.name] when
         * [file] is not contained in any [sourceDirs].
         */
        fun resolveRelativePath(
            file: File,
            sourceDirs: Iterable<File>,
            rootNamespace: String = "",
        ): String {
            for (srcDir in sourceDirs) {
                if (file.startsWith(srcDir)) {
                    val relative = file.relativeTo(srcDir).invariantSeparatorsPath
                    if (rootNamespace.isNotEmpty()) {
                        val prefix = rootNamespace.replace('.', '/') + "/"
                        if (relative.startsWith(prefix)) return relative.removePrefix(prefix)
                    }
                    return relative
                }
            }
            return file.name
        }
    }
}
