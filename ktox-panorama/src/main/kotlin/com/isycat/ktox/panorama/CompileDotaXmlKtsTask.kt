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
import java.net.URLClassLoader

/**
 * Gradle task that compiles `.dota.xml.kts` Kotlin Script layout files into Panorama XML.
 *
 * Each `.dota.xml.kts` file in [sourceDir] is evaluated using [XMLUtils][dslClasspath] from
 * `com.isycat.ktox:dota-panorama-layout-dsl`, which evaluates the script and serializes the
 * DSL result to a Dota 2 Panorama XML layout string.  The resulting `.xml` file is written to
 * [outputDir] at the same relative path, with the `.dota.xml.kts` extension replaced by `.xml`.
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

    @TaskAction
    fun compile() {
        val srcDir = sourceDir.get().asFile
        val outDir = outputDir.get().asFile

        val ktsFiles =
            srcDir
                .walkTopDown()
                .filter { it.isFile && it.name.endsWith(".dota.xml.kts") }
                .toList()

        if (ktsFiles.isEmpty()) return

        outDir.mkdirs()

        val toXmlStringMethod = resolveXmlUtilsMethod(dslClasspath.files)

        for (ktsFile in ktsFiles) {
            val xmlString =
                runCatching { toXmlStringMethod(ktsFile) }.getOrElse {
                    error("Failed to compile ${ktsFile.name}: ${it.cause ?: it}")
                }

            // Strip ".dota.xml.kts" → "<basename>.xml"
            val outputName = ktsFile.name.removeSuffix(".dota.xml.kts") + ".xml"
            val relParent = ktsFile.relativeTo(srcDir).parentFile
            val outSubDir = if (relParent != null) File(outDir, relParent.path) else outDir
            outSubDir.mkdirs()
            File(outSubDir, outputName).writeText(xmlString)

            logger.lifecycle("[ktox panorama] Compiled ${ktsFile.name} → $outputName")
        }
    }

    companion object {
        /**
         * Locates `XMLUtils.toXmlString(File)` on the supplied [classpath] JARs and returns
         * a callable wrapper.  Uses a [URLClassLoader] child of the current classloader so
         * that DSL library classes are isolated from the plugin's own classloader while still
         * having access to the JDK / Gradle / Kotlin runtime.
         */
        fun resolveXmlUtilsMethod(classpath: Set<File>): (File) -> String {
            val urls = classpath.map { it.toURI().toURL() }.toTypedArray()
            val loader = URLClassLoader(urls, CompileDotaXmlKtsTask::class.java.classLoader)

            val xmlUtilsClass =
                runCatching { loader.loadClass("com.isycat.ktox.panorama.XMLUtils") }.getOrElse {
                    error(
                        "XMLUtils class not found — ensure com.isycat.ktox:dota-panorama-layout-dsl is " +
                            "on the dotaXmlDslClasspath. Cause: $it",
                    )
                }
            val method =
                xmlUtilsClass.methods
                    .firstOrNull { m -> m.name == "toXmlString" && m.parameterCount == 1 }
                    ?: error(
                        "XMLUtils.toXmlString(File) not found in ${xmlUtilsClass.name} — " +
                            "check dota-panorama-layout-dsl version.",
                    )

            return { file -> method.invoke(null, file) as String }
        }
    }
}
