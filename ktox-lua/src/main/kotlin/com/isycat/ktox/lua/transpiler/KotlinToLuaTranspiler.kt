package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.lua.LuaClassMode
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.jvm.compiler.EnvironmentConfigFiles
import org.jetbrains.kotlin.cli.jvm.compiler.KotlinCoreEnvironment
import org.jetbrains.kotlin.com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.psi.KtFile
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
     */
    fun transpile(
        sourceFile: File,
        classMode: LuaClassMode = LuaClassMode.LUA_METATABLE,
        skipRequirePackages: Set<String> = FileTranspiler.DEFAULT_SKIP_REQUIRE_PACKAGES,
        rootNamespace: String = "",
    ): String {
        val ktFile = parseFile(sourceFile)
        return FileTranspiler(ktFile, classMode, skipRequirePackages, rootNamespace).transpile()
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
