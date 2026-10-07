package com.isycat.ktox.js

import java.io.File
import java.net.URLClassLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

/**
 * The transpiler class initialises in a loader without the Kotlin compiler, and its companion answers the runtime
 * library's files there: the compiler is on no consumer's build classpath (the transpile tasks resolve it into their
 * workers), and the build's own loader may still ask the class what needs no compiler. The companion's eager keep-set
 * initialised KtoxKotlinRuntime, whose keys are the compiler's: NoClassDefFoundError at class init.
 */
class TranspilerLoadsWithoutTheCompilerTest {
    @Test
    fun `the transpiler class initialises without the compiler`() {
        // The transpiler's classes from where this JVM loaded them: a built jar of this module on the classpath may be older.
        val own = File(KotlinToJsTranspiler::class.java.protectionDomain.codeSource.location.toURI())
        val entries =
            System.getProperty("java.class.path").split(File.pathSeparator)
                .map(::File)
                .filter { it.exists() && !it.name.startsWith("kotlin-compiler-embeddable") && !(it.name.startsWith("ktox-js") && it != own) }
        val loader = URLClassLoader((listOf(own) + entries).distinct().map { it.toURI().toURL() }.toTypedArray(), ClassLoader.getPlatformClassLoader())
        try {
            assertEquals(null, runCatching { Class.forName("org.jetbrains.kotlin.psi.KtFile", false, loader) }.getOrNull(), "no compiler class in the loader")
            val transpiler = Class.forName(KotlinToJsTranspiler::class.java.name, true, loader)
            assertNotSame(KotlinToJsTranspiler::class.java, transpiler)
            val companion = transpiler.getField("Companion").get(null)
            val files = companion.javaClass.getMethod("getRuntimeLibraryFiles").invoke(companion) as Map<*, *>
            assertTrue(files.isNotEmpty(), "the runtime library's files are read without the compiler")
        } finally {
            loader.close()
        }
    }
}
