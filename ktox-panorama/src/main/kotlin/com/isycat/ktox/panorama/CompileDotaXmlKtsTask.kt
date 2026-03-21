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

        val scriptEvaluator = resolveXmlUtilsMethod(dslClasspath.files)

        for (ktsFile in ktsFiles) {
            val xmlString =
                runCatching { scriptEvaluator(ktsFile) }.getOrElse {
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
         * Builds a `(File) -> String` evaluator that:
         * 1. Evaluates a `.dota.xml.kts` Kotlin script via `BasicJvmScriptingHost` using
         *    `PanoramaScriptCompilationConfiguration` and `PanoramaScriptEvaluationConfiguration`
         *    from `com.isycat.ktox:dota-panorama-layout-dsl`.
         * 2. Obtains the `DotaPanoramaScript` instance from the evaluation result.
         * 3. Calls `getCollected()` to get the list of top-level `DslNode` objects populated
         *    by the script.
         * 4. Serializes each `DslNode` to XML via `XmlUtils.toXmlString()` (Kotlin top-level
         *    extension function in `com.isycat.ktox.panorama.dsl`) and joins the results.
         *
         * `DslContext` is thread-local, so evaluating scripts on separate threads is safe.
         * Each new `root {}` call in the script resets the context via `DslContext.clear()`.
         *
         * A [URLClassLoader] child of the current classloader is used so that the DSL library
         * classes are loaded fresh from [classpath] while still sharing the JDK and Kotlin
         * runtime with the Gradle build.
         */
        fun resolveXmlUtilsMethod(classpath: Set<File>): (File) -> String {
            val urls = classpath.map { it.toURI().toURL() }.toTypedArray()
            val loader = URLClassLoader(urls, CompileDotaXmlKtsTask::class.java.classLoader)

            // Set the thread context classloader for the entire setup phase so that any
            // static initializers triggered by loadClass() / getField("INSTANCE") — in
            // particular PanoramaScript*Configuration.INSTANCE, which configure the
            // compilation classpath via dependenciesFromClassloader / dependenciesFromCurrentContext
            // at class-load time — see the correct URLClassLoader rather than the Gradle
            // build classloader.
            val prevCtxLoader = Thread.currentThread().contextClassLoader
            Thread.currentThread().contextClassLoader = loader

            val host: Any
            val evalMethod: java.lang.reflect.Method
            val fileScriptSourceCtor: java.lang.reflect.Constructor<*>
            val compConfig: Any
            val evalConfig: Any
            val successClass: Class<*>
            val successGetValue: java.lang.reflect.Method
            val getReports: java.lang.reflect.Method
            val getReturnValue: java.lang.reflect.Method
            val getScriptInstance: java.lang.reflect.Method
            val getCollected: java.lang.reflect.Method
            val toXmlString: java.lang.reflect.Method

            try {
                // ── Scripting host ─────────────────────────────────────────────────────
                // kotlin.script.experimental.jvmhost.BasicJvmScriptingHost (no-arg ctor)
                val hostClass =
                    runCatching {
                        loader.loadClass("kotlin.script.experimental.jvmhost.BasicJvmScriptingHost")
                    }.getOrElse {
                        error(
                            "BasicJvmScriptingHost not found — ensure com.isycat.ktox:dota-panorama-layout-dsl " +
                                "and its kotlin-scripting-jvm-host transitive dep are on dotaXmlDslClasspath. Cause: $it",
                        )
                    }
                host = hostClass.getDeclaredConstructor().newInstance()

                // ── Script configurations ──────────────────────────────────────────────
                // Accessed here (while context classloader == loader) so that their static
                // init blocks run with the correct URLClassLoader context and pick up the
                // DSL JARs for dependenciesFromClassloader / dependenciesFromCurrentContext.
                val compClass =
                    loader.loadClass("com.isycat.dota.panorama.dsl.PanoramaScriptCompilationConfiguration")
                compConfig = compClass.getField("INSTANCE").get(null)

                val evalCfgClass =
                    loader.loadClass("com.isycat.dota.panorama.dsl.PanoramaScriptEvaluationConfiguration")
                evalConfig = evalCfgClass.getField("INSTANCE").get(null)

                // ── eval method ────────────────────────────────────────────────────────
                val sourceCodeClass = loader.loadClass("kotlin.script.experimental.api.SourceCode")
                val compilConfigClass =
                    loader.loadClass("kotlin.script.experimental.api.ScriptCompilationConfiguration")
                val evalConfigClass =
                    loader.loadClass("kotlin.script.experimental.api.ScriptEvaluationConfiguration")
                evalMethod =
                    hostClass.getMethod("eval", sourceCodeClass, compilConfigClass, evalConfigClass)

                // ── FileScriptSource ───────────────────────────────────────────────────
                val fileScriptSourceClass =
                    loader.loadClass("kotlin.script.experimental.host.FileScriptSource")
                fileScriptSourceCtor =
                    fileScriptSourceClass.getConstructor(File::class.java, String::class.java)

                // ── Result accessors ───────────────────────────────────────────────────
                successClass =
                    loader.loadClass("kotlin.script.experimental.api.ResultWithDiagnostics\$Success")
                successGetValue = successClass.getMethod("getValue")
                getReports =
                    loader
                        .loadClass("kotlin.script.experimental.api.ResultWithDiagnostics")
                        .getMethod("getReports")

                val evaluationResultClass =
                    loader.loadClass("kotlin.script.experimental.api.EvaluationResult")
                getReturnValue = evaluationResultClass.getMethod("getReturnValue")

                val resultValueClass = loader.loadClass("kotlin.script.experimental.api.ResultValue")
                getScriptInstance = resultValueClass.getMethod("getScriptInstance")

                // ── DotaPanoramaScript.getCollected() ──────────────────────────────────
                val scriptClass =
                    loader.loadClass("com.isycat.dota.panorama.dsl.DotaPanoramaScript")
                getCollected = scriptClass.getMethod("getCollected")

                // ── XmlUtils.toXmlString(DslNode<*>) ──────────────────────────────────
                // Kotlin top-level extension fun in XmlUtils.kt → JVM class XmlUtilsKt
                val xmlUtilsClass =
                    runCatching { loader.loadClass("com.isycat.ktox.panorama.dsl.XmlUtilsKt") }
                        .getOrElse {
                            error(
                                "com.isycat.ktox.panorama.dsl.XmlUtilsKt not found — check " +
                                    "panorama-layout-kts is a transitive dep of dota-panorama-layout-dsl. Cause: $it",
                            )
                        }
                val dslNodeClass = loader.loadClass("com.isycat.ktox.panorama.dsl.DslNode")
                toXmlString =
                    xmlUtilsClass.methods.firstOrNull {
                        it.name == "toXmlString" &&
                            it.parameterCount == 1 &&
                            it.parameterTypes[0].isAssignableFrom(dslNodeClass)
                    }
                        ?: error(
                            "XmlUtils.toXmlString(DslNode<*>) not found in XmlUtilsKt — " +
                                "check dota-panorama-layout-dsl version.",
                        )
            } finally {
                Thread.currentThread().contextClassLoader = prevCtxLoader
            }

            return { file ->
                // Restore the DSL URLClassLoader as the context classloader for the duration
                // of the eval() call.  The Kotlin scripting compiler uses getContextClassLoader()
                // in several places when resolving compiler plug-ins and script dependencies.
                val prevEvalCtxLoader = Thread.currentThread().contextClassLoader
                Thread.currentThread().contextClassLoader = loader
                try {
                    val scriptSource = fileScriptSourceCtor.newInstance(file, null)
                    val result = evalMethod.invoke(host, scriptSource, compConfig, evalConfig)

                    if (!successClass.isInstance(result)) {
                        @Suppress("UNCHECKED_CAST")
                        val reports = getReports.invoke(result) as List<*>
                        error("Script evaluation failed for ${file.name}: ${reports.joinToString("\n")}")
                    }

                    val evalResult = successGetValue.invoke(result)
                    val returnValue = getReturnValue.invoke(evalResult)
                    val scriptInstance =
                        getScriptInstance.invoke(returnValue)
                            ?: error("Script instance is null for ${file.name} — script may have failed silently")

                    @Suppress("UNCHECKED_CAST")
                    val collected = getCollected.invoke(scriptInstance) as List<*>

                    if (collected.isEmpty()) {
                        error(
                            "No DSL nodes collected from ${file.name} — " +
                                "ensure the script body contains at least one top-level root { } block.",
                        )
                    }

                    collected.joinToString("\n") { node ->
                        toXmlString.invoke(null, node) as String
                    }
                } finally {
                    Thread.currentThread().contextClassLoader = prevEvalCtxLoader
                }
            }
        }
    }
}
