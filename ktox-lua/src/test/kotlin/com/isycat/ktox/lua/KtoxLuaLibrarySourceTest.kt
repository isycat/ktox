package com.isycat.ktox.lua

import com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask
import java.io.File
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit tests for ktox library source helpers in [TranspileKotlinToLuaTask].
 *
 * Covers [TranspileKotlinToLuaTask.Companion.copyKtoxLuaLibrarySources] (classpath JAR scanning)
 * and [TranspileKotlinToLuaTask.Companion.resolveLibrarySourceFile] (source resolution).
 */
class KtoxLuaLibrarySourceTest {

    private lateinit var tempDir: File
    private lateinit var outputDir: File
    private lateinit var cacheDir: File

    @BeforeTest
    fun setUp() {
        tempDir = Files.createTempDirectory("ktox-lib-test").toFile()
        outputDir = File(tempDir, "output").also { it.mkdirs() }
        cacheDir = File(tempDir, "cache").also { it.mkdirs() }
    }

    @AfterTest
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    // -------------------------------------------------------------------------
    // copyKtoxLuaLibrarySources — JAR descriptor scanning
    // -------------------------------------------------------------------------

    @Test
    fun `copyKtoxLuaLibrarySources copies Lua files listed in descriptor`() {
        val luaContent = "-- test library\nfunction foo() end\n"
        val jar = createTestJar(
            descriptor = "events.lua=com/example/lib/events.lua",
            resources = mapOf("com/example/lib/events.lua" to luaContent),
        )

        TranspileKotlinToLuaTask.copyKtoxLuaLibrarySources(listOf(jar), outputDir)

        val outFile = File(outputDir, "events.lua")
        assertTrue(outFile.exists(), "Output file should be copied from JAR descriptor")
        assertEquals(luaContent, outFile.readText())
    }

    @Test
    fun `copyKtoxLuaLibrarySources preserves subdirectory structure`() {
        val luaContent = "function bar() end\n"
        val jar = createTestJar(
            descriptor = "com/example/lib/bar.lua=com/example/lib/bar.lua",
            resources = mapOf("com/example/lib/bar.lua" to luaContent),
        )

        TranspileKotlinToLuaTask.copyKtoxLuaLibrarySources(listOf(jar), outputDir)

        val outFile = File(outputDir, "com/example/lib/bar.lua")
        assertTrue(outFile.exists())
        assertEquals(luaContent, outFile.readText())
    }

    @Test
    fun `copyKtoxLuaLibrarySources silently skips JARs without descriptor`() {
        val jar = createTestJar(
            descriptor = null,
            resources = mapOf("some/file.lua" to "-- no descriptor"),
        )

        // Should not throw and output dir should remain empty.
        TranspileKotlinToLuaTask.copyKtoxLuaLibrarySources(listOf(jar), outputDir)

        assertEquals(0, outputDir.listFiles()?.size ?: 0)
    }

    @Test
    fun `copyKtoxLuaLibrarySources handles multiple JARs`() {
        val jar1 = createTestJar(
            descriptor = "lib1.lua=lib1/lib1.lua",
            resources = mapOf("lib1/lib1.lua" to "-- lib1"),
        )
        val jar2 = createTestJar(
            descriptor = "lib2.lua=lib2/lib2.lua",
            resources = mapOf("lib2/lib2.lua" to "-- lib2"),
        )

        TranspileKotlinToLuaTask.copyKtoxLuaLibrarySources(listOf(jar1, jar2), outputDir)

        assertTrue(File(outputDir, "lib1.lua").exists())
        assertTrue(File(outputDir, "lib2.lua").exists())
    }

    // -------------------------------------------------------------------------
    // resolveLibrarySourceFile — source resolution
    // -------------------------------------------------------------------------

    @Test
    fun `resolveLibrarySourceFile resolves relative path next to Kotlin source`() {
        val luaContent = "-- relative lua\n"
        val kotlinFile = File(tempDir, "events.kt").also { it.createNewFile() }
        val luaFile = File(tempDir, "events.lua").also { it.writeText(luaContent) }

        val result = TranspileKotlinToLuaTask.resolveLibrarySourceFile(
            source = "events.lua",
            kotlinSourceFile = kotlinFile,
            classpath = emptyList(),
            downloadCacheDir = cacheDir,
        )

        assertNotNull(result)
        assertEquals(luaFile.canonicalPath, result.canonicalPath)
    }

    @Test
    fun `resolveLibrarySourceFile returns null for missing relative path`() {
        val kotlinFile = File(tempDir, "events.kt").also { it.createNewFile() }

        val result = TranspileKotlinToLuaTask.resolveLibrarySourceFile(
            source = "nonexistent.lua",
            kotlinSourceFile = kotlinFile,
            classpath = emptyList(),
            downloadCacheDir = cacheDir,
        )

        assertNull(result, "Should return null when the relative source file does not exist")
    }

    @Test
    fun `resolveLibrarySourceFile extracts classpath resource from JAR`() {
        val luaContent = "-- classpath resource\n"
        val jar = createTestJar(
            descriptor = null,
            resources = mapOf("com/example/lib/events.lua" to luaContent),
        )
        val kotlinFile = File(tempDir, "events.kt").also { it.createNewFile() }

        val result = TranspileKotlinToLuaTask.resolveLibrarySourceFile(
            source = "classpath:com/example/lib/events.lua",
            kotlinSourceFile = kotlinFile,
            classpath = listOf(jar),
            downloadCacheDir = cacheDir,
        )

        assertNotNull(result, "Classpath resource should be resolved from JAR")
        assertEquals(luaContent, result.readText())
    }

    @Test
    fun `resolveLibrarySourceFile returns null when classpath resource not found`() {
        val jar = createTestJar(descriptor = null, resources = emptyMap())
        val kotlinFile = File(tempDir, "events.kt").also { it.createNewFile() }

        val result = TranspileKotlinToLuaTask.resolveLibrarySourceFile(
            source = "classpath:missing/events.lua",
            kotlinSourceFile = kotlinFile,
            classpath = listOf(jar),
            downloadCacheDir = cacheDir,
        )

        assertNull(result)
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Creates a JAR in [tempDir] containing [resources] and optionally a
     * `META-INF/ktox-lua-library.properties` descriptor with the given [descriptor] content.
     */
    private fun createTestJar(
        descriptor: String?,
        resources: Map<String, String>,
    ): File {
        val jarFile = File(tempDir, "test-${System.nanoTime()}.jar")
        JarOutputStream(jarFile.outputStream()).use { jar ->
            if (descriptor != null) {
                jar.putNextEntry(JarEntry(TranspileKotlinToLuaTask.LUA_LIBRARY_DESCRIPTOR))
                jar.write("# ktox test\n$descriptor\n".toByteArray())
                jar.closeEntry()
            }
            for ((path, content) in resources) {
                jar.putNextEntry(JarEntry(path))
                jar.write(content.toByteArray())
                jar.closeEntry()
            }
        }
        return jarFile
    }
}
