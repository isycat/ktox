package com.isycat.ktox.lua

import com.isycat.ktox.core.gradle.KtoxTranspileTask
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Unit tests for the [KtoxTranspileTask.Companion.resolveRelativePath] helper.
 *
 * The function must work correctly on all platforms — in particular it must not
 * rely on a specific path separator character, because [File.relativeTo] returns
 * backslash-separated paths on Windows.
 */
class TranspileKotlinToLuaTaskTest {

    private lateinit var srcDir: File
    private lateinit var otherDir: File

    @BeforeTest
    fun setUp() {
        srcDir = Files.createTempDirectory("ktox-src").toFile()
        otherDir = Files.createTempDirectory("ktox-other").toFile()
    }

    @AfterTest
    fun tearDown() {
        srcDir.deleteRecursively()
        otherDir.deleteRecursively()
    }

    // -------------------------------------------------------------------------
    // No rootNamespace
    // -------------------------------------------------------------------------

    @Test
    fun `no namespace returns full relative path with forward slashes`() {
        val file = File(srcDir, "com/example/Foo.kt").also { it.parentFile.mkdirs(); it.createNewFile() }
        val result = KtoxTranspileTask.resolveRelativePath(file, listOf(srcDir), "")
        assertEquals("com/example/Foo.kt", result)
    }

    @Test
    fun `top-level file returns just the filename`() {
        val file = File(srcDir, "Main.kt").also { it.createNewFile() }
        val result = KtoxTranspileTask.resolveRelativePath(file, listOf(srcDir), "")
        assertEquals("Main.kt", result)
    }

    // -------------------------------------------------------------------------
    // With rootNamespace stripping
    // -------------------------------------------------------------------------

    @Test
    fun `rootNamespace prefix is stripped from relative path`() {
        val file = File(srcDir, "com/example/math/Calculator.kt")
            .also { it.parentFile.mkdirs(); it.createNewFile() }
        val result = KtoxTranspileTask.resolveRelativePath(file, listOf(srcDir), "com.example")
        assertEquals("math/Calculator.kt", result)
    }

    @Test
    fun `rootNamespace matching entire path leaves just filename`() {
        val file = File(srcDir, "com/example/Main.kt")
            .also { it.parentFile.mkdirs(); it.createNewFile() }
        val result = KtoxTranspileTask.resolveRelativePath(file, listOf(srcDir), "com.example")
        assertEquals("Main.kt", result)
    }

    @Test
    fun `rootNamespace that does not match path is ignored`() {
        val file = File(srcDir, "org/other/Util.kt")
            .also { it.parentFile.mkdirs(); it.createNewFile() }
        val result = KtoxTranspileTask.resolveRelativePath(file, listOf(srcDir), "com.example")
        assertEquals("org/other/Util.kt", result)
    }

    // -------------------------------------------------------------------------
    // File not in any source directory
    // -------------------------------------------------------------------------

    @Test
    fun `file outside all source dirs returns filename only`() {
        val file = File(otherDir, "com/example/Foo.kt")
            .also { it.parentFile.mkdirs(); it.createNewFile() }
        val result = KtoxTranspileTask.resolveRelativePath(file, listOf(srcDir), "com.example")
        assertEquals("Foo.kt", result)
    }

    // -------------------------------------------------------------------------
    // Multiple source directories
    // -------------------------------------------------------------------------

    @Test
    fun `correct source dir is matched when multiple are provided`() {
        val secondSrcDir = Files.createTempDirectory("ktox-src2").toFile()
        try {
            val file = File(secondSrcDir, "com/example/Service.kt")
                .also { it.parentFile.mkdirs(); it.createNewFile() }
            val result = KtoxTranspileTask.resolveRelativePath(file, listOf(srcDir, secondSrcDir), "com.example")
            assertEquals("Service.kt", result)
        } finally {
            secondSrcDir.deleteRecursively()
        }
    }
}
