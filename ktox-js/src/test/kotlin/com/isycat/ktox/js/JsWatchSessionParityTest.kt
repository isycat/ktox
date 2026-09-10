package com.isycat.ktox.js

import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * The `dev` watch session must emit what the full build emits, and the full build parses a local
 * project dependency's SOURCES as resolution context. The session took none: a shared module's
 * value class was a name the frontend could not resolve, so pocket2's panorama constructed
 * `new ItemSlot()` and tested `instanceof MoveSlot` where the full build writes the erased value.
 */
class JsWatchSessionParityTest {
    private lateinit var tempDir: File

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("ktox-js-watch-parity").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `resolution sources shape the output and emit nothing`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        val shared = File(tempDir, "shared").apply { mkdirs() }
        File(shared, "Slots.kt").writeText(
            """
            @JvmInline
            value class MoveSlot(
                val index: Int,
            )
            """.trimIndent(),
        )
        File(src, "Use.kt").writeText(
            """
            fun bump(slot: MoveSlot): Int = slot.index + 1

            fun probe(): Int = bump(MoveSlot(4))
            """.trimIndent(),
        )
        val out = File(tempDir, "out")
        KotlinToJsWatchSession(
            sourceDirs = listOf(src),
            rootNamespace = "",
            skipImportPackages = emptySet(),
            outDir = out,
            detailedPerformanceLogging = false,
            resolutionSourceDirs = listOf(shared),
        ).use { it.initialBuild() }

        val use = File(out, "Use.js").readText()
        assertFalse(File(out, "Slots.js").exists(), "a resolution source emits nothing:\n$use")
        assertFalse(use.contains("new MoveSlot") || use.contains(".index"), "the value class erases to its value:\n$use")
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + use + "\n" +
                "console.log(String(probe()));\n"
        val file = File(tempDir, "watch-parity.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "node failed:\n$output\n$use")
        assertEquals("5", output.trim(), use)
    }
}
