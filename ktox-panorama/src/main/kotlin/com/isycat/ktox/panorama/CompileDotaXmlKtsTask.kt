package com.isycat.ktox.panorama

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File


/**
 * Gradle task that compiles `.dota.xml.kts` Kotlin Script layout files into Panorama XML.
 *
 * Each `.dota.xml.kts` file in [sourceDir] is evaluated using the Kotlin scripting engine
 * with the `DotaPanoramaScript` template from `com.isycat.ktox:dota-panorama-layout-dsl`.
 * The script's collected [DslNode][com.isycat.ktox.panorama.dsl.DslNode] tree is serialized
 * to a Dota 2 Panorama XML layout string via
 * [XmlUtils.toXmlString][com.isycat.ktox.panorama.dsl.XmlUtils].
 * The resulting `.xml` file is written to [outputDir] at the same relative path, with the
 * `.dota.xml.kts` extension replaced by `.xml`.
 *
 * Each script is evaluated on a dedicated thread with a thread-local [DslContext] so that
 * concurrent evaluation of multiple scripts is safe.
 *
 * Every document — a `.dota.xml.kts` script or a standalone `@PanoramaView` — renders under its own
 * [DocumentClassLoaders.forDocument] loader; see that class for why.
 *
 * Inputs:  `*.dota.xml.kts` files under [sourceDir]
 * Outputs: corresponding `*.xml` files under [outputDir]
 */
@CacheableTask
abstract class CompileDotaXmlKtsTask : DefaultTask() {
    /** Source directory containing `.dota.xml.kts` layout scripts.  Defaults to `src/main/layout`. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDir: DirectoryProperty

    /** Destination directory for compiled `.xml` layout files. */
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    /**
     * Which layouts under [outputDir] this task produced, one relative path a line. Its outputs share
     * that directory with copyPanoramaLayout's, so ownership is recorded rather than guessed: this
     * task removes the layouts it produced before and no longer produces (a deleted script, a removed
     * standalone view), and the copy sync preserves exactly these.
     */
    @get:org.gradle.api.tasks.OutputFile
    abstract val producedLayoutsManifest: org.gradle.api.file.RegularFileProperty

    /**
     * Classpath of the `com.isycat.ktox:dota-panorama-layout-dsl` library (and its
     * transitive deps).  Resolved from the `dotaXmlDslClasspath` configuration created by
     * [KtoxPanoramaPlugin] in the consuming project.
     *
     * Declared as `@Classpath` so that Gradle resolves this configuration during
     * input fingerprinting (before the task action) and participates in UP-TO-DATE
     * checking — a new version of the DSL library triggers a recompile.
     */
    @get:Classpath
    abstract val dslClasspath: ConfigurableFileCollection

    /**
     * Compiled class directories and JARs from the consuming project's main source set.
     * Added to the URLClassLoader so that `.dota.xml.kts` scripts can import functions and
     * classes defined in the project's `src/main/kotlin` and `src/main/layout` directories.
     *
     * Wired by [KtoxPanoramaPlugin] from `sourceSets.main.output.classesDirs`.
     */
    @get:Classpath
    abstract val scriptExtraClasspath: ConfigurableFileCollection

    @TaskAction
    fun compile() {
        val srcDir = sourceDir.get().asFile
        val outDir = outputDir.get().asFile

        val ktsFiles =
            srcDir
                .walkTopDown()
                .filter { it.isFile && it.name.endsWith(".dota.xml.kts") }
                .toList()

        outDir.mkdirs()

        val produced = LinkedHashSet<String>()
        if (ktsFiles.isNotEmpty()) {
            val scriptEvaluator = PanoramaLayoutRenderer.resolveXmlUtilsMethod(dslClasspath.files, scriptExtraClasspath.files)

            for (ktsFile in ktsFiles) {
                val xmlString = scriptEvaluator(ktsFile)

                // Strip ".dota.xml.kts" → "<basename>.xml"
                val outputName = ktsFile.name.removeSuffix(".dota.xml.kts") + ".xml"
                val relParent = ktsFile.relativeTo(srcDir).parentFile
                val outSubDir = if (relParent != null) File(outDir, relParent.path) else outDir
                outSubDir.mkdirs()
                File(outSubDir, outputName).writeText(xmlString)
                produced += File(outSubDir, outputName).relativeTo(outDir).invariantSeparatorsPath

                logger.lifecycle("[ktox panorama] Compiled ${ktsFile.name} → $outputName")
            }
        }

        produced += PanoramaLayoutRenderer.generateStandaloneViewLayouts(dslClasspath.files, scriptExtraClasspath.files, outDir) { logger.lifecycle(it) }
        val manifest = producedLayoutsManifest.get().asFile
        for (stale in PanoramaLayoutRenderer.readProducedLayouts(manifest) - produced) {
            if (File(outDir, stale).delete()) logger.lifecycle("[ktox panorama] removed stale layout $stale")
        }
        PanoramaLayoutRenderer.writeProducedLayouts(manifest, produced)
    }
    /** The renderer's functions, kept here for callers that reached them through the task. */
    companion object {
        fun resolveXmlUtilsMethod(
            classpath: Set<File>,
            extraClasspath: Set<File> = emptySet(),
        ): (File) -> String = PanoramaLayoutRenderer.resolveXmlUtilsMethod(classpath, extraClasspath)

        fun generateStandaloneViewLayouts(
            dslClasspath: Set<File>,
            projectClasses: Set<File>,
            outDir: File,
            logger: org.gradle.api.logging.Logger,
        ): List<String> = PanoramaLayoutRenderer.generateStandaloneViewLayouts(dslClasspath, projectClasses, outDir) { logger.lifecycle(it) }

        fun resolveSassCompileFunction(): Pair<AutoCloseable, (File) -> String> = PanoramaLayoutRenderer.resolveSassCompileFunction()

        internal fun deleteBrokenBundledSassExecutableDir(failure: Throwable): Boolean =
            PanoramaLayoutRenderer.deleteBrokenBundledSassExecutableDir(failure)

        internal fun extractBundledSassExecutableDir(failure: Throwable): File? =
            PanoramaLayoutRenderer.extractBundledSassExecutableDir(failure)

        internal fun isBundledProviderTempPath(file: File): Boolean = PanoramaLayoutRenderer.isBundledProviderTempPath(file)
    }
}
