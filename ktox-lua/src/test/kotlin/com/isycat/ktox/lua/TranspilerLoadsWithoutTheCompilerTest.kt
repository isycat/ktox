package com.isycat.ktox.lua

import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame

/**
 * The transpiler class loads, and its companion answers what needs no compiler, in a loader that has none: the Kotlin
 * compiler is on no consumer's build classpath (the transpile tasks resolve it into their workers), and a task that only
 * asks which runtime libs a deployed tree requires (ktox-dota's staging) runs in the build's own loader. The companion's
 * eager keep-set initialised KtoxKotlinRuntime, whose keys are the compiler's: NoClassDefFoundError at class init.
 */
class TranspilerLoadsWithoutTheCompilerTest {
    /**
     * This JVM's classpath without the compiler, under the platform loader (nothing else answers a compiler class), the
     * transpiler's classes from where this JVM loaded them: a built jar of this module on the classpath may be older.
     */
    private fun loaderWithoutTheCompiler(): URLClassLoader {
        val own = File(KotlinToLuaTranspiler::class.java.protectionDomain.codeSource.location.toURI())
        val entries =
            System.getProperty("java.class.path").split(File.pathSeparator)
                .map(::File)
                .filter { it.exists() && !it.name.startsWith("kotlin-compiler-embeddable") && !(it.name.startsWith("ktox-lua") && it != own) }
        return URLClassLoader((listOf(own) + entries).distinct().map { it.toURI().toURL() }.toTypedArray(), ClassLoader.getPlatformClassLoader())
    }

    @Test
    fun `the transpiler class initialises without the compiler and names the runtime libs a tree deploys`() {
        val dir = Files.createTempDirectory("ktox-lua-no-compiler").toFile()
        try {
            File(dir, "game.lua").writeText("local m = ktox_require(\"ktox_math\")\nreturn m\n")
            val loader = loaderWithoutTheCompiler()
            try {
                assertEquals(
                    null,
                    runCatching { Class.forName("org.jetbrains.kotlin.psi.KtFile", false, loader) }.getOrNull(),
                    "the loader sees no compiler class",
                )
                val transpiler = Class.forName(KotlinToLuaTranspiler::class.java.name, true, loader)
                assertNotSame(KotlinToLuaTranspiler::class.java, transpiler)
                val companion = transpiler.getField("Companion").get(null)
                @Suppress("UNCHECKED_CAST")
                val libs = companion.javaClass.getMethod("detectDeployedRuntimeLibs", File::class.java).invoke(companion, dir) as Set<String>
                assertEquals(setOf("ktox_math"), libs)
            } finally {
                loader.close()
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
