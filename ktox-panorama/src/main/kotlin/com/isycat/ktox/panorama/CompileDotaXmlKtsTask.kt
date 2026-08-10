package com.isycat.ktox.panorama

import de.larsgrefer.sass.embedded.SassCompilerFactory
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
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
import java.net.URL
import java.net.URLClassLoader

/**
 * The two-loader split every layout render runs under.
 *
 * [shared] holds the DSL library and the Kotlin scripting host, loaded ONCE per render session: the
 * scripts register their tree into `DslContext`'s statics and the caller reads it back out, so a
 * second copy of those classes would leave every document emitting nothing.
 *
 * [forDocument] mints a fresh child per DOCUMENT, owning only the CONSUMER's compiled classes. A
 * `@PanoramaView object`'s DSL registration IS its class initialiser, which runs once per
 * classloader — so this is what makes a bare `MyOverlay` reference place the panel in every document
 * that references it, in any render order, rather than only in whichever document the build reached
 * first. Delegation is parent-first, so DSL classes that a consumer's own classpath also carries
 * (`panorama-layout-kts` is a compileOnly dependency there) still resolve to [shared] — the child
 * can only define what the parent cannot.
 */
internal class DocumentClassLoaders(
    dslClasspath: Set<File>,
    consumerClasspath: Set<File>,
    parent: ClassLoader = CompileDotaXmlKtsTask::class.java.classLoader,
) {
    val shared: ClassLoader = URLClassLoader(dslClasspath.classpathUrls(), parent)

    private val consumerUrls = consumerClasspath.classpathUrls()

    fun forDocument(): URLClassLoader = URLClassLoader(consumerUrls, shared)

    private companion object {
        fun Set<File>.classpathUrls(): Array<URL> =
            filter { it.exists() }.map { it.toURI().toURL() }.toTypedArray()
    }
}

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

        if (ktsFiles.isNotEmpty()) {
            val scriptEvaluator = resolveXmlUtilsMethod(dslClasspath.files, scriptExtraClasspath.files)

            for (ktsFile in ktsFiles) {
                val xmlString = scriptEvaluator(ktsFile)

                // Strip ".dota.xml.kts" → "<basename>.xml"
                val outputName = ktsFile.name.removeSuffix(".dota.xml.kts") + ".xml"
                val relParent = ktsFile.relativeTo(srcDir).parentFile
                val outSubDir = if (relParent != null) File(outDir, relParent.path) else outDir
                outSubDir.mkdirs()
                File(outSubDir, outputName).writeText(xmlString)

                logger.lifecycle("[ktox panorama] Compiled ${ktsFile.name} → $outputName")
            }
        }

        generateStandaloneViewLayouts(dslClasspath.files, scriptExtraClasspath.files, outDir, logger)
    }

    companion object {
        private const val PANORAMA_VIEW_ANNOTATION = "com.isycat.ktox.panorama.dsl.PanoramaView"
        private const val XML_UTILS_CLASS = "com.isycat.ktox.panorama.dsl.XmlUtilsKt"
        private const val CUSTOM_UI_ELEMENT_CLASS = "com.isycat.ktox.panorama.dsl.CustomUIElementKt"
        private const val AUTO_INJECT_SNIPPETS_CLASS = "com.isycat.ktox.panorama.dsl.AutoInjectSnippetViews"

        /**
         * Walks [projectClasses] DIRECTORIES and yields every class annotated `@PanoramaView`,
         * paired with its `mode` name — the one scan both the FILE-document generator and the
         * snippet auto-inject registration filter from. Classes that fail to LOAD are skipped
         * silently: a project's compiled output legitimately contains classes whose compileOnly
         * deps are absent here (the ktox transpile target's types).
         */
        private fun scanPanoramaViews(
            projectClasses: Set<File>,
            loader: ClassLoader,
        ): List<Pair<Class<*>, String>> =
            projectClasses.filter { it.isDirectory }.flatMap { dir ->
                dir
                    .walkTopDown()
                    .filter { it.isFile && it.extension == "class" && !it.name.contains('$') }
                    .mapNotNull { classFile ->
                        val className =
                            classFile
                                .relativeTo(dir)
                                .path
                                .removeSuffix(".class")
                                .replace(File.separatorChar, '.')
                        val clazz =
                            try {
                                Class.forName(className, false, loader)
                            } catch (_: Throwable) {
                                return@mapNotNull null
                            }
                        val ann =
                            try {
                                clazz.annotations.firstOrNull {
                                    it.annotationClass.java.name == PANORAMA_VIEW_ANNOTATION
                                }
                            } catch (_: Throwable) {
                                return@mapNotNull null
                            } ?: return@mapNotNull null
                        // mode read by NAME to keep this module free of a DSL compile dependency.
                        val mode =
                            ann.annotationClass.java
                                .getMethod("mode")
                                .invoke(ann)
                                ?.toString() ?: return@mapNotNull null
                        clazz to mode
                    }.toList()
            }

        /**
         * Registers every `@PanoramaView(mode = SNIPPET)` class with the DSL's
         * [AutoInjectSnippetViews] registry, from [loader]'s copy of the classes — called once per
         * document, so the views a document injects are the ones its own loader defines. Root
         * document renders then inject these classes' `<snippet>` defs automatically: an annotated
         * class only ever instantiated in code still resolves at runtime, with no hand-declaration
         * anywhere.
         */
        private fun registerAutoInjectSnippetViews(
            projectClasses: Set<File>,
            loader: ClassLoader,
        ) {
            val snippetViews =
                scanPanoramaViews(projectClasses, loader)
                    // DEFAULT infers snippet-ness from the instance (id-less -> snippet), so both
                    // modes register; the injection constructs the view and skips non-snippets.
                    // OBJECT declarations are excluded WITHOUT touching them (checking the static
                    // INSTANCE field does not initialize): an object view is an id'd placed
                    // singleton, never a snippet - and constructing it here would consume its
                    // one-time DSL registration before its real placement.
                    .filter { (clazz, mode) ->
                        (mode == "SNIPPET" || mode == "DEFAULT") &&
                            clazz.fields.none { it.name == "INSTANCE" }
                    }.map { (clazz, _) -> clazz }
            loader
                .loadClass(AUTO_INJECT_SNIPPETS_CLASS)
                .getMethod("set", List::class.java)
                .invoke(null, snippetViews)
        }

        /**
         * Every class in [projectClasses] DIRECTORIES (compiled project output — jars are deps,
         * never scanned) annotated `@PanoramaView(standalone = true)` is rendered as its own
         * complete layout document and written to [outDir], named by the DSL's
         * `standaloneLayoutFileName` contract — the same one `CustomUIElement(view)` uses to
         * reference the file, so name and reference cannot drift.
         *
         * Everything DSL-side goes through reflection on [DocumentClassLoaders.shared], the same
         * split script evaluation uses: this module has no compile-time dependency on the DSL
         * library. Classes that fail to LOAD are skipped silently — a project's compiled output
         * legitimately contains classes whose compileOnly deps are absent here (the ktox transpile
         * target's types); only a class that IS a standalone view and fails to RENDER is an error.
         */
        fun generateStandaloneViewLayouts(
            dslClasspath: Set<File>,
            projectClasses: Set<File>,
            outDir: File,
            logger: org.gradle.api.logging.Logger,
        ) {
            val classDirs = projectClasses.filter { it.isDirectory }
            if (classDirs.isEmpty()) return

            val loaders = DocumentClassLoaders(dslClasspath, projectClasses)
            val xmlUtils = loaders.shared.loadClass(XML_UTILS_CLASS)
            val render = xmlUtils.getMethod("renderStandaloneViewDocument", Class::class.java)
            val fileNameFor =
                loaders.shared
                    .loadClass(CUSTOM_UI_ELEMENT_CLASS)
                    .getMethod("standaloneLayoutFileName", Class::class.java)

            // NAMES only: each view renders from its own document loader's copy of the class, and
            // the scan deliberately never initializes one.
            val standaloneViewNames =
                loaders.forDocument().use { scanLoader ->
                    scanPanoramaViews(projectClasses, scanLoader)
                        .filter { (_, mode) -> mode == "FILE" }
                        .map { (clazz, _) -> clazz.name }
                }

            for (viewName in standaloneViewNames) {
                val documentLoader = loaders.forDocument()
                val prevCtxLoader = Thread.currentThread().contextClassLoader
                Thread.currentThread().contextClassLoader = documentLoader
                try {
                    // Orphan snippet views must resolve in the standalone documents too.
                    registerAutoInjectSnippetViews(projectClasses, documentLoader)

                    val viewClass = Class.forName(viewName, false, documentLoader)
                    // Reflective invocation wraps any render failure in InvocationTargetException —
                    // surface the CAUSE (the actual error, e.g. a view constructor throwing during
                    // layout capture) instead of an opaque wrapper that needs --stacktrace to read.
                    val xml =
                        try {
                            render.invoke(null, viewClass) as String
                        } catch (e: java.lang.reflect.InvocationTargetException) {
                            val cause = e.cause ?: e
                            throw org.gradle.api.GradleException(
                                "Standalone view $viewName failed to render: ${cause.message}",
                                cause,
                            )
                        }
                    val outputName = fileNameFor.invoke(null, viewClass) as String
                    File(outDir, outputName).writeText(xml)
                    logger.lifecycle(
                        "[ktox panorama] Standalone view ${viewClass.simpleName} → $outputName",
                    )
                } finally {
                    Thread.currentThread().contextClassLoader = prevCtxLoader
                    documentLoader.close()
                }
            }
        }

        private const val SASS_EXECUTABLE_MISSING_PREFIX = "No (unique) executable file found in "
        private const val BUNDLED_PACKAGE_PROVIDER_SEGMENT =
            "de.larsgrefer.sass.embedded.connection.BundledPackageProvider"

        /**
         * Builds a `(File) -> String` evaluator that:
         * 1. Evaluates a `.dota.xml.kts` Kotlin script via `BasicJvmScriptingHost` with
         *    `PanoramaScriptCompilationConfiguration.INSTANCE` (compilation) and an augmented
         *    evaluation configuration that provides a `DotaPanoramaScript` instance as the
         *    implicit receiver required by the compiled script class.
         * 2. Extracts the script's return value (the top-level `root` instance) from
         *    `EvaluationResult.returnValue.value`.
         * 3. Looks up the corresponding `DslNode` in `DslContext.identityMap`.
         * 4. Serializes the `DslNode` to XML via `XmlUtils.toXmlString()` (Kotlin top-level
         *    extension function compiled as `XmlUtilsKt` in JVM).
         *
         * **How DSL results are collected:**
         * `root {}` calls `DslContext.clear()` then `push()/pop()` around its builder block.
         * After the block, it registers itself into `DslContext.identityMap`.
         * `DslContext.current()` (the stack peek) is therefore empty after `root {}` returns,
         * so `DotaPanoramaScript.getCollected()` always returns an empty list.
         * The correct retrieval path is: script return value → identityMap lookup → DslNode.
         *
         * **Why a `DotaPanoramaScript` scope instance is needed:**
         * `PanoramaScriptCompilationConfiguration` declares
         * `implicitReceivers(DotaPanoramaScope::class)`.  The Kotlin compiler therefore
         * generates a script class whose constructor takes one `DotaPanoramaScope` argument.
         * `PanoramaScriptEvaluationConfiguration.INSTANCE` does not supply this receiver, so
         * the evaluation would fail with "wrong number of arguments: 0 expected: 1".
         * We create a fresh `DotaPanoramaScript()` instance (which implements `DotaPanoramaScope`)
         * and pass it as the implicit receiver in the evaluation configuration.
         *
         * **Thread-safety:**
         * `DslContext` is a thread-local singleton.  The scope instance is stateless (all DSL
         * state lives in `DslContext`).  Sequential file evaluations on the same thread are clean
         * because each `root {}` calls `DslContext.clear()` before building its tree.
         *
         * The DSL library classes load once, fresh from [classpath], into
         * [DocumentClassLoaders.shared] — while still sharing the JDK and Kotlin runtime with the
         * Gradle build. Each evaluated FILE gets its own child loader for the consumer's classes
         * from [extraClasspath]; the compiled script class is loaded under it, so a `@PanoramaView
         * object`'s class initialiser — its DSL registration — runs once per document.
         */
        fun resolveXmlUtilsMethod(
            classpath: Set<File>,
            extraClasspath: Set<File> = emptySet(),
        ): (File) -> String {
            val loaders = DocumentClassLoaders(classpath, extraClasspath)
            val shared = loaders.shared

            // Set the thread context classloader for the entire setup phase so that any
            // static initializers triggered by loadClass() / getField("INSTANCE") — in
            // particular PanoramaScriptCompilationConfiguration.INSTANCE, which calls
            // dependenciesFromClassloader / dependenciesFromCurrentContext at class-load time —
            // see BOTH halves of the render classpath rather than the Gradle build classloader.
            // That snapshot is the script COMPILER's classpath, which must carry the consumer's
            // classes for a script's imports of them to resolve.
            val prevCtxLoader = Thread.currentThread().contextClassLoader
            Thread.currentThread().contextClassLoader = loaders.forDocument()

            val host: Any
            val evalMethod: java.lang.reflect.Method
            val fileScriptSourceCtor: java.lang.reflect.Constructor<*>
            val compConfig: Any
            val evalConfigFor: (ClassLoader) -> Any
            val successClass: Class<*>
            val successGetValue: java.lang.reflect.Method
            val getReports: java.lang.reflect.Method
            val getReturnValue: java.lang.reflect.Method
            val resultValueValueClass: Class<*>
            val getValueMethod: java.lang.reflect.Method

            @Suppress("LocalVariableName")
            val identityMapThreadLocal: ThreadLocal<*>
            val toXmlString: java.lang.reflect.Method
            val dslNodeClass: Class<*>
            val getSeverityMethod: java.lang.reflect.Method
            val renderMethod: java.lang.reflect.Method
            val severityDebug: Any
            val severityInfo: Any

            try {
                // ── Scripting host ─────────────────────────────────────────────────────
                val hostClass =
                    runCatching {
                        shared.loadClass("kotlin.script.experimental.jvmhost.BasicJvmScriptingHost")
                    }.getOrElse {
                        error(
                            "BasicJvmScriptingHost not found — ensure com.isycat.ktox:dota-panorama-layout-dsl " +
                                "and its kotlin-scripting-jvm-host transitive dep are on dotaXmlDslClasspath. Cause: $it",
                        )
                    }
                host = hostClass.getDeclaredConstructor().newInstance()

                // ── Compilation configuration ──────────────────────────────────────────
                val compClass =
                    shared.loadClass("com.isycat.dota.panorama.dsl.PanoramaScriptCompilationConfiguration")
                compConfig = compClass.getField("INSTANCE").get(null)

                // ── eval method ────────────────────────────────────────────────────────
                val sourceCodeClass = shared.loadClass("kotlin.script.experimental.api.SourceCode")
                val compilConfigClass =
                    shared.loadClass("kotlin.script.experimental.api.ScriptCompilationConfiguration")
                val evalConfigClass =
                    shared.loadClass("kotlin.script.experimental.api.ScriptEvaluationConfiguration")
                evalMethod =
                    hostClass.getMethod("eval", sourceCodeClass, compilConfigClass, evalConfigClass)

                // ── FileScriptSource ───────────────────────────────────────────────────
                val fileScriptSourceClass =
                    shared.loadClass("kotlin.script.experimental.host.FileScriptSource")
                fileScriptSourceCtor =
                    fileScriptSourceClass.getConstructor(File::class.java, String::class.java)

                // ── Result accessors ───────────────────────────────────────────────────
                successClass =
                    shared.loadClass("kotlin.script.experimental.api.ResultWithDiagnostics\$Success")
                successGetValue = successClass.getMethod("getValue")
                getReports =
                    shared
                        .loadClass("kotlin.script.experimental.api.ResultWithDiagnostics")
                        .getMethod("getReports")

                // ── ScriptDiagnostic severity filtering ───────────────────────────────
                // Used to suppress DEBUG/INFO noise (JDK module loading, JVM setup) and
                // only surface WARNING/ERROR/FATAL messages to the user.
                val scriptDiagnosticClass =
                    shared.loadClass("kotlin.script.experimental.api.ScriptDiagnostic")
                getSeverityMethod = scriptDiagnosticClass.getMethod("getSeverity")
                // render(withSeverity=true, withLocation=true, withException=true, withStackTrace=false)
                renderMethod =
                    scriptDiagnosticClass.getMethod(
                        "render",
                        Boolean::class.javaPrimitiveType!!,
                        Boolean::class.javaPrimitiveType!!,
                        Boolean::class.javaPrimitiveType!!,
                        Boolean::class.javaPrimitiveType!!,
                    )
                val severityClass =
                    shared.loadClass("kotlin.script.experimental.api.ScriptDiagnostic\$Severity")
                severityDebug = severityClass.getField("DEBUG").get(null)
                severityInfo = severityClass.getField("INFO").get(null)

                val evaluationResultClass =
                    shared.loadClass("kotlin.script.experimental.api.EvaluationResult")
                getReturnValue = evaluationResultClass.getMethod("getReturnValue")

                // ResultValue.Value.getValue() returns the script's last expression value
                // (the top-level `root` instance when the script ends with `root { ... }`).
                resultValueValueClass =
                    shared.loadClass("kotlin.script.experimental.api.ResultValue\$Value")
                getValueMethod = resultValueValueClass.getMethod("getValue")

                // ── DslContext.identityMap ─────────────────────────────────────────────
                // Maps each DSL element instance (root, Panel, Label, …) → its DslNode.
                // After root{} returns, this is the only place root's DslNode is reachable.
                val dslContextClass =
                    shared.loadClass("com.isycat.ktox.panorama.dsl.DslContext")
                val dslContextInstance = dslContextClass.getField("INSTANCE").get(null)
                @Suppress("UNCHECKED_CAST")
                identityMapThreadLocal =
                    dslContextClass
                        .getMethod("getIdentityMap")
                        .invoke(dslContextInstance) as ThreadLocal<*>

                // ── DotaPanoramaScript scope + augmented eval config ───────────────────
                // PanoramaScriptCompilationConfiguration declares implicitReceivers(DotaPanoramaScope::class).
                // The compiled script class constructor takes one DotaPanoramaScope argument.
                // PanoramaScriptEvaluationConfiguration.INSTANCE does not supply it; we do.
                val scriptClass =
                    shared.loadClass("com.isycat.dota.panorama.dsl.DotaPanoramaScript")
                val scope = scriptClass.getDeclaredConstructor().newInstance()

                val baseEvalCfgClass =
                    shared.loadClass("com.isycat.dota.panorama.dsl.PanoramaScriptEvaluationConfiguration")
                val baseEvalConfig = baseEvalCfgClass.getField("INSTANCE").get(null)

                val evalConfigBuilderClass =
                    shared.loadClass(
                        "kotlin.script.experimental.api.ScriptEvaluationConfiguration\$Builder",
                    )
                val propertiesBuilderClass =
                    shared.loadClass("kotlin.script.experimental.util.PropertiesCollection\$Builder")
                val keyClass =
                    shared.loadClass("kotlin.script.experimental.util.PropertiesCollection\$Key")
                val builderInvokeMethod =
                    propertiesBuilderClass.getMethod("invoke", keyClass, Any::class.java)

                val evalKtClass =
                    shared.loadClass("kotlin.script.experimental.api.ScriptEvaluationKt")
                val evalKeysClass =
                    shared.loadClass("kotlin.script.experimental.api.ScriptEvaluationConfigurationKeys")
                val getImplicitReceiversMethod =
                    evalKtClass.getMethod("getImplicitReceivers", evalKeysClass)
                // Builder implements ScriptEvaluationConfigurationKeys — use a temp instance
                val tempBuilder =
                    evalConfigBuilderClass
                        .getConstructor(Iterable::class.java)
                        .newInstance(emptyList<Any>())
                val implicitReceiversConfigKey = getImplicitReceiversMethod.invoke(null, tempBuilder)

                // jvm.baseClassLoader is the PARENT of the classloader the host defines the
                // compiled script class in, so it decides which copy of the consumer's view classes
                // the script's references resolve to — the per-document one.
                val jvmEvalKtClass =
                    shared.loadClass("kotlin.script.experimental.jvm.JvmScriptEvaluationKt")
                val jvmEvalKeysClass =
                    shared.loadClass("kotlin.script.experimental.jvm.JvmScriptEvaluationConfigurationKeys")
                val jvmEvalKeys =
                    jvmEvalKtClass.getMethod("getJvm", evalKeysClass).invoke(null, tempBuilder)
                val baseClassLoaderConfigKey =
                    jvmEvalKtClass
                        .getMethod("getBaseClassLoader", jvmEvalKeysClass)
                        .invoke(null, jvmEvalKeys)

                val unitInstance = shared.loadClass("kotlin.Unit").getField("INSTANCE").get(null)
                val function1Class = shared.loadClass("kotlin.jvm.functions.Function1")
                val scopeList = listOf(scope)

                val evalCfgCtor =
                    evalConfigClass.getConstructor(Iterable::class.java, function1Class)
                evalConfigFor = { documentLoader ->
                    // Proxy: Function1<ScriptEvaluationConfiguration.Builder, Unit>
                    val builderSetterProxy =
                        java.lang.reflect.Proxy.newProxyInstance(
                            shared,
                            arrayOf(function1Class),
                        ) { _, _, args ->
                            builderInvokeMethod.invoke(args[0], implicitReceiversConfigKey, scopeList)
                            builderInvokeMethod.invoke(args[0], baseClassLoaderConfigKey, documentLoader)
                            unitInstance
                        }
                    evalCfgCtor.newInstance(listOf(baseEvalConfig), builderSetterProxy)
                }

                // ── XmlUtils.toXmlString(DslNode<*>) ──────────────────────────────────
                val xmlUtilsClass =
                    runCatching { shared.loadClass("com.isycat.ktox.panorama.dsl.XmlUtilsKt") }
                        .getOrElse {
                            error(
                                "com.isycat.ktox.panorama.dsl.XmlUtilsKt not found — check " +
                                    "panorama-layout-kts is a transitive dep of dota-panorama-layout-dsl. Cause: $it",
                            )
                        }
                dslNodeClass = shared.loadClass("com.isycat.ktox.panorama.dsl.DslNode")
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
                // This document's own loader is the context classloader for the duration of the
                // eval() call — the Kotlin scripting compiler uses getContextClassLoader() in
                // several places when resolving compiler plug-ins and script dependencies.
                val documentLoader = loaders.forDocument()
                val prevEvalCtxLoader = Thread.currentThread().contextClassLoader
                Thread.currentThread().contextClassLoader = documentLoader
                try {
                    // Orphan snippet views (annotated, never placed) inject into every root document
                    // — registered per document, from this document's own copy of the classes.
                    registerAutoInjectSnippetViews(extraClasspath, documentLoader)

                    val scriptSource = fileScriptSourceCtor.newInstance(file, null)
                    val result =
                        evalMethod.invoke(host, scriptSource, compConfig, evalConfigFor(documentLoader))

                    if (!successClass.isInstance(result)) {
                        @Suppress("UNCHECKED_CAST")
                        val allReports = getReports.invoke(result) as List<*>
                        // Filter to WARNING/ERROR/FATAL — skip DEBUG/INFO noise (JDK module
                        // loading messages, JVM setup details, etc.) and the obsolete
                        // -Xcontext-receivers deprecation warning that comes from the DSL
                        // library's PanoramaScriptCompilationConfiguration.  That flag is
                        // in the library's own compiler args; we can't change it here, but
                        // we can suppress the noisy diagnostic until the library is updated.
                        val significant =
                            allReports.filter { report ->
                                if (report == null) return@filter false
                                val sev = getSeverityMethod.invoke(report)
                                if (sev == severityDebug || sev == severityInfo) return@filter false
                                val rendered =
                                    renderMethod.invoke(
                                        report,
                                        false,
                                        false,
                                        false,
                                        false,
                                    ) as String
                                val isContextReceiversWarning =
                                    rendered.contains("Xcontext-receivers") ||
                                        rendered.contains("context receivers")
                                !isContextReceiversWarning
                            }
                        val reportText =
                            (significant.ifEmpty { allReports }).joinToString("\n") { report ->
                                if (report == null) {
                                    "null"
                                } // withSeverity=true, withLocation=true, withException=true, withStackTrace=true
                                else {
                                    renderMethod.invoke(report, true, true, true, true) as String
                                }
                            }
                        throw GradleException("Failed to compile ${file.name}:\n$reportText")
                    }

                    val evalResult = successGetValue.invoke(result)
                    val returnValue = getReturnValue.invoke(evalResult)

                    // The script's last expression is the root {} constructor call.
                    // Its value is the `root` instance stored as ResultValue.Value.value.
                    if (!resultValueValueClass.isInstance(returnValue)) {
                        throw GradleException(
                            "Script ${file.name} did not produce a value result — " +
                                "ensure the script body ends with a top-level root { } expression.",
                        )
                    }
                    val rootElement = getValueMethod.invoke(returnValue)

                    // After root{} returns, its DslNode lives only in DslContext.identityMap.
                    @Suppress("UNCHECKED_CAST")
                    val identityMap =
                        identityMapThreadLocal.get() as? Map<*, *>
                            ?: throw GradleException(
                                "DslContext.identityMap is null for ${file.name} — DslContext was not initialized",
                            )

                    val rootDslNode =
                        identityMap[rootElement]
                            ?: throw GradleException(
                                "root DslNode not found in DslContext.identityMap for ${file.name} — " +
                                    "ensure the script body ends with a top-level root { } expression.",
                            )

                    if (!dslNodeClass.isInstance(rootDslNode)) {
                        throw GradleException(
                            "Unexpected type in DslContext.identityMap for ${file.name}: ${rootDslNode.javaClass}",
                        )
                    }

                    toXmlString.invoke(null, rootDslNode) as String
                } finally {
                    Thread.currentThread().contextClassLoader = prevEvalCtxLoader
                    documentLoader.close()
                }
            }
        }

        /**
         * Creates a bundled Dart Sass [SassCompiler] and returns it paired with a
         * `(File) -> String` function that compiles a single `.sass` or `.scss` source
         * file and returns the resulting CSS string.
         *
         * The [SassCompiler] wraps a long-lived Dart Sass subprocess and is
         * [AutoCloseable]; callers **must** close the returned handle when the
         * compilation session ends (e.g. in a `try/finally` block or via `use {}`).
         *
         * The compilation function may throw [de.larsgrefer.sass.embedded.SassCompilationFailedException]
         * on a syntax error, or [java.io.IOException] if the subprocess is unavailable.
         *
         * @throws java.io.IOException if the bundled Dart Sass binary cannot be unpacked.
         */
        fun resolveSassCompileFunction(): Pair<AutoCloseable, (File) -> String> {
            var compiler = createBundledSassCompilerWithRecovery()
            var closed = false
            val compilerLock = Any()

            val handle =
                AutoCloseable {
                    synchronized(compilerLock) {
                        if (!closed) {
                            closed = true
                            compiler.close()
                        }
                    }
                }

            val compile: (File) -> String = { file ->
                synchronized(compilerLock) {
                    if (closed) {
                        throw IllegalStateException("Sass compiler has already been closed")
                    }

                    try {
                        compiler.compileFile(file).css
                    } catch (failure: Throwable) {
                        if (!deleteBrokenBundledSassExecutableDir(failure)) throw failure

                        val previousCompiler = compiler
                        val closeFailure = runCatching { previousCompiler.close() }.exceptionOrNull()
                        compiler =
                            runCatching { createBundledSassCompilerWithRecovery(allowRecovery = false) }
                                .getOrElse { recreateFailure ->
                                    if (closeFailure != null) recreateFailure.addSuppressed(closeFailure)
                                    throw recreateFailure
                                }
                        compiler.compileFile(file).css
                    }
                }
            }

            return Pair(handle, compile)
        }

        private fun createBundledSassCompilerWithRecovery(allowRecovery: Boolean = true) =
            runCatching { SassCompilerFactory.bundled() }
                .recoverCatching { failure ->
                    if (!allowRecovery || !deleteBrokenBundledSassExecutableDir(failure)) throw failure
                    SassCompilerFactory.bundled()
                }.getOrThrow()

        internal fun deleteBrokenBundledSassExecutableDir(failure: Throwable): Boolean {
            val dir = extractBundledSassExecutableDir(failure) ?: return false
            if (!isBundledProviderTempPath(dir)) return false
            if (!dir.exists()) return true
            return runCatching { dir.deleteRecursively() }.getOrDefault(false)
        }

        internal fun extractBundledSassExecutableDir(failure: Throwable): File? {
            val matchingMessage =
                generateSequence(failure) { it.cause }
                    .mapNotNull { it.message }
                    .firstOrNull { it.contains(SASS_EXECUTABLE_MISSING_PREFIX) }
                    ?: return null

            val rawPath =
                matchingMessage
                    .substringAfter(SASS_EXECUTABLE_MISSING_PREFIX, "")
                    .lineSequence()
                    .firstOrNull()
                    ?.trim()
                    ?.trim('"', '\'', '`')
                    ?.trimEnd('.', ',', ';', ':')
                    .orEmpty()

            if (rawPath.isEmpty()) return null
            return File(rawPath)
        }

        internal fun isBundledProviderTempPath(file: File): Boolean {
            val normalizedPath =
                runCatching { file.toPath().toAbsolutePath().normalize() }.getOrNull()
                    ?: return false
            val tmpPath =
                runCatching {
                    File(System.getProperty("java.io.tmpdir")).toPath().toAbsolutePath().normalize()
                }.getOrNull()
                    ?: return false
            if (!normalizedPath.startsWith(tmpPath)) return false

            return normalizedPath.toString().contains(BUNDLED_PACKAGE_PROVIDER_SEGMENT)
        }
    }
}
