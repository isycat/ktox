package com.isycat.ktox.core

import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtPsiFactory
import java.io.File

/**
 * Language-agnostic base class for tools that parse and analyse Kotlin source
 * files using the Kotlin PSI (Program Structure Interface).
 *
 * A single [KotlinCoreEnvironment] is created per instance and reused across
 * multiple calls to amortise the JVM warm-up cost.  Subclasses (e.g.
 * `KotlinToXTranspiler`) extend this class to add language-specific
 * transpilation or analysis logic on top of the shared parsing infrastructure.
 *
 * Instances must be [close]d when no longer needed to release the underlying
 * IntelliJ/PSI resources.
 *
 * Basic usage:
 * ```kotlin
 * KotlinParser().use { parser ->
 *     val pkg = parser.packageOf(sourceFile)
 *     val index = parser.buildSymbolIndex(allFiles, sourceDirs)
 * }
 * ```
 */
open class KotlinParser : AutoCloseable {

    private val disposable = Disposer.newDisposable("KotlinParser")

    /** PSI factory shared by all parse calls on this instance. */
    protected val psiFactory: KtPsiFactory
    
    val project get() = env.project

    private lateinit var env: KotlinCoreEnvironment

    init {
        val config = CompilerConfiguration().apply {
            put(CommonConfigurationKeys.MESSAGE_COLLECTOR_KEY, MessageCollector.NONE)
        }
        env = KotlinCoreEnvironment.createForProduction(
            disposable,
            config,
            EnvironmentConfigFiles.JVM_CONFIG_FILES,
        )
        psiFactory = KtPsiFactory(env.project, markGenerated = false)
    }

    /**
     * Parse [sourceFile] and return its PSI representation as a [KtFile].
     *
     * The file is read from disk on each call.  Callers that need to parse
     * the same file multiple times should cache the result themselves.
     */
    fun parseFile(sourceFile: File): KtFile =
        psiFactory.createFile(sourceFile.name, sourceFile.readText())

    /**
     * Return the Kotlin package name declared at the top of [sourceFile],
     * or an empty string if there is none.
     */
    fun packageOf(sourceFile: File): String =
        parseFile(sourceFile).packageFqName.asString()

    /**
     * Build a symbol index mapping every top-level Kotlin declaration FQN to
     * the require path of the source file that will contain it after transpilation.
     *
     * The index enables transpilers to correctly resolve imports of top-level
     * *functions* and *properties* (whose last FQN segment is lower-camel and
     * therefore does not match a file name) to the actual file that defines them,
     * and to deduplicate require calls when multiple symbols come from the same file.
     *
     * @param sourceFiles all Kotlin source files in the project.
     * @param sourceDirs  all source-set root directories used to compute the
     *   relative path of each file.
     * @param rootNamespace package prefix to strip from paths (e.g.
     *   `"com.example"`).  Pass an empty string for no stripping.
     */
    fun buildSymbolIndex(
        sourceFiles: Iterable<File>,
        sourceDirs: Iterable<File>,
        rootNamespace: String = "",
    ): Map<String, String> {
        val index = mutableMapOf<String, String>()
        val rootPrefix = if (rootNamespace.isNotEmpty())
            rootNamespace.replace('.', '/') + "/"
        else ""
        for (file in sourceFiles) {
            try {
                val ktFile = parseFile(file)
                val pkg = ktFile.packageFqName.asString()
                val requirePath = run {
                    val srcDir = sourceDirs.firstOrNull { file.startsWith(it) }
                    val rel = if (srcDir != null)
                        file.relativeTo(srcDir).invariantSeparatorsPath
                    else file.name
                    val stripped = if (rootPrefix.isNotEmpty() && rel.startsWith(rootPrefix))
                        rel.removePrefix(rootPrefix)
                    else rel
                    stripped.removeSuffix(".kt")
                }
                for (decl in ktFile.declarations) {
                    val name = (decl as? KtNamedDeclaration)?.name ?: continue
                    val fqn = if (pkg.isEmpty()) name else "$pkg.$name"
                    index[fqn] = requirePath
                }
            } catch (e: Exception) {
                System.err.println("[ktox] Warning: failed to index ${file.name}: ${e.message}")
            }
        }
        return index
    }

    /**
     * Finds any annotation on [annotated] that carries the `@TranspilerOverride`
     * annotation.
     *
     * To support this without a full TypeContext, we check if the annotation's
     * declaration is among the [sourceFiles] and if it is annotated with
     * `@TranspilerOverride`.
     */
    fun findTranspilerOverride(
        annotated: KtAnnotated,
        sourceFiles: Iterable<KtFile>,
    ): Pair<String, String>? {
        for (entry in annotated.annotationEntries) {
            val shortName = entry.shortName?.asString() ?: continue
            // Search for the declaration of this annotation
            for (file in sourceFiles) {
                val decl = file.declarations.filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
                    .firstOrNull { it.isAnnotation() && it.name == shortName } ?: continue

                val overrideEntry = decl.annotationEntries.firstOrNull {
                    it.shortName?.asString() == KtTranspilerOverride::class.simpleName
                } ?: continue

                val transpilerClass = stringArgument(overrideEntry, 0) ?: continue
                val target = enumArgument(overrideEntry, 1) ?: continue
                return transpilerClass to target
            }
        }
        return null
    }

    override fun close() {
        Disposer.dispose(disposable)
    }
}
