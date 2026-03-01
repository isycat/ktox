package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.lua.LuaClassMode
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtPsiFactory
import java.io.File

/**
 * Entry point for transpiling a single Kotlin source file to Lua.
 *
 * A single [KotlinCoreEnvironment] is created per instance and reused across
 * multiple [transpile] / [packageOf] calls to amortise the setup cost.
 */
class KotlinToLuaTranspiler : AutoCloseable {

    private val disposable = Disposer.newDisposable("KotlinToLuaTranspiler")
    private val psiFactory: KtPsiFactory

    init {
        val config = CompilerConfiguration().apply {
            put(CommonConfigurationKeys.MESSAGE_COLLECTOR_KEY, MessageCollector.NONE)
        }
        val env = KotlinCoreEnvironment.createForProduction(
            disposable,
            config,
            EnvironmentConfigFiles.JVM_CONFIG_FILES,
        )
        psiFactory = KtPsiFactory(env.project, markGenerated = false)
    }

    /**
     * Transpile [sourceFile] and return the resulting Lua source as a string.
     *
     * @param classMode controls how Kotlin classes are lowered to Lua.
     *   Defaults to [LuaClassMode.LUA_METATABLE].
     * @param skipRequirePackages import FQN prefixes that should not generate
     *   a `require()` call.  Defaults to
     *   [FileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES].
     * @param rootNamespace package prefix stripped from `require()` paths.
     *   Empty string (default) means no stripping.
     * @param symbolIndex project-wide map from declaration FQN to require path,
     *   built by [buildSymbolIndex].  Used to resolve function/property imports
     *   to their containing file and to deduplicate require calls.
     */
    fun transpile(
        sourceFile: File,
        classMode: LuaClassMode = LuaClassMode.LUA_METATABLE,
        skipRequirePackages: Set<String> = FileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        kotlinRelativePath: String = sourceFile.name,
    ): String {
        val ktFile = parseFile(sourceFile)
        return FileTranspiler(ktFile, classMode, skipRequirePackages, rootNamespace, symbolIndex, kotlinRelativePath).transpile()
    }

    /**
     * Like [transpile] but also returns the source mapping.
     *
     * @see FileTranspiler.transpileWithMapping
     */
    fun transpileWithMapping(
        sourceFile: File,
        classMode: LuaClassMode = LuaClassMode.LUA_METATABLE,
        skipRequirePackages: Set<String> = FileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES,
        rootNamespace: String = "",
        symbolIndex: Map<String, String> = emptyMap(),
        kotlinRelativePath: String = sourceFile.name,
    ): TranspileResult {
        val ktFile = parseFile(sourceFile)
        return FileTranspiler(ktFile, classMode, skipRequirePackages, rootNamespace, symbolIndex, kotlinRelativePath)
            .transpileWithMapping()
    }

    /**
     * Build a symbol index mapping every top-level Kotlin declaration FQN to
     * the require path of the `.lua` file that will contain it.
     *
     * This allows [FileTranspiler.emitRequires] to correctly map imports of
     * top-level *functions* and *properties* (whose last FQN segment is
     * lower-camel, not matching a file name) to the actual file require path.
     *
     * @param sourceFiles all Kotlin source files in the project.
     * @param sourceDirs  all source-set root directories (used to compute the
     *   relative path of each file, mirroring [resolveRelativePath]).
     * @param rootNamespace package prefix to strip from paths (same value
     *   passed to [transpile]).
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
                // Compute the require path for this file (same logic as resolveRelativePath).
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
                // The file will also fail during transpilation and be reported there.
                System.err.println("[ktox-lua] Warning: failed to index ${file.name}: ${e.message}")
            }
        }
        return index
    }

    /**
     * Scan all [sourceFiles] for imports of kotlin.math, kotlin.random, kotlin.uuid,
     * or kotlin.time and return the set of ktox_ Lua library names that are needed
     * (e.g. `"ktox_math"`, `"ktox_random"`).
     *
     * Used by [TranspileKotlinToLuaTask] to decide which companion Lua files to copy
     * into the output directory.
     */
    fun detectStdlibLibs(sourceFiles: Iterable<File>): Set<String> {
        val libs = mutableSetOf<String>()
        for (file in sourceFiles) {
            try {
                val ktFile = parseFile(file)
                libs.addAll(FileTranspiler(ktFile).requiredStdlibLibs())
            } catch (_: Exception) {
                // Ignore parse failures; they'll be reported during transpilation.
            }
        }
        return libs
    }

    /**
     * Return the Kotlin package name declared at the top of [sourceFile],
     * or an empty string if there is none.
     */
    fun packageOf(sourceFile: File): String =
        parseFile(sourceFile).packageFqName.asString()

    override fun close() {
        Disposer.dispose(disposable)
    }

    private fun parseFile(sourceFile: File): KtFile =
        psiFactory.createFile(sourceFile.name, sourceFile.readText())
}
