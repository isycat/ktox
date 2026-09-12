package com.isycat.ktox.js

import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The `dev` watch session must emit what the full build emits — on its initial build and on every
 * batch after it (see the Lua twin for the mechanism). The full build parses a local project
 * dependency's SOURCES as resolution context; the session took none, so pocket2's panorama
 * constructed `new ItemSlot()` where the full build writes the erased value.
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

    private fun session(
        src: File,
        out: File,
        shared: File? = null,
        scratch: File = File(tempDir, "scratch-${out.name}"),
    ) = KotlinToJsWatchSession(
        sourceDirs = listOf(src),
        rootNamespace = "",
        skipImportPackages = emptySet(),
        outDir = out,
        resolutionSourceDirs = listOfNotNull(shared),
        scratchDir = scratch,
        envConfig = JsEnvConfig(printlnFunctionName = "\$.Msg", printFunctionName = "\$.Msg"),
    )

    private fun outputs(dir: File): Map<String, String> =
        dir
            .walkTopDown()
            .filter { it.isFile && it.extension == "js" }
            .associate { it.relativeTo(dir).invariantSeparatorsPath to it.readText() }

    private fun freshBuild(
        src: File,
        shared: File? = null,
    ): Map<String, String> {
        val out = File(tempDir, "fresh-" + System.nanoTime())
        session(src, out, shared, scratch = File(tempDir, "fresh-scratch-" + System.nanoTime())).use { it.initialBuild() }
        return outputs(out)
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
        session(src, out, shared).use { it.initialBuild() }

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

    /** The environment's print function is the build task's, not the transpiler's default. */
    @Test
    fun `the session emits with the configured environment`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        File(src, "Say.kt").writeText("fun say() { println(\"hi\") }\n")
        val out = File(tempDir, "out")
        session(src, out).use { it.initialBuild() }
        val say = File(out, "Say.js").readText()
        assertContains(say, "\$.Msg(", message = say)
        assertFalse(say.contains("console.log"), say)
    }

    @Test
    fun `a body edit after the initial build emits what a fresh build emits`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        File(src, "Pure.kt").writeText("interface PureUnit\n")
        File(src, "Mend.kt").writeText("fun PureUnit.mend(amount: Int): Int = amount + 1\n\nval PureUnit.tag: String get() = \"unit\"\n")
        val use = File(src, "Use.kt")
        use.writeText("fun probe(unit: PureUnit): String = unit.tag + \":\" + unit.mend(3)\n")
        val out = File(tempDir, "out")
        session(src, out).use { session ->
            session.initialBuild()
            use.writeText("fun probe(unit: PureUnit): String = unit.mend(5).toString() + \"/\" + unit.tag\n")
            val batch = session.onBatch(changed = setOf(use), deleted = emptySet())
            assertEquals(setOf(use), batch.processed)
            assertEquals(freshBuild(src), outputs(out))
        }
    }

    @Test
    fun `a resolution source change re-emits the consumers, matching a fresh build`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        val shared = File(tempDir, "shared").apply { mkdirs() }
        val slots = File(shared, "Slots.kt")
        slots.writeText("@JvmInline\nvalue class MoveSlot(val index: Int)\n")
        File(src, "Use.kt").writeText("fun bump(slot: MoveSlot): Int = slot.index + 1\n\nfun probe(): Int = bump(MoveSlot(4))\n")
        val out = File(tempDir, "out")
        session(src, out, shared).use { session ->
            session.initialBuild()
            assertFalse(File(out, "Use.js").readText().contains("new MoveSlot"))
            slots.writeText("class MoveSlot(val index: Int)\n")
            val batch = session.onBatch(changed = setOf(slots), deleted = emptySet())
            assertEquals(setOf(File(src, "Use.kt")), batch.affected, "the consumer mentions the reshaped class")
            val use = File(out, "Use.js").readText()
            assertContains(use, "new MoveSlot", message = "a plain class is constructed, not erased:\n$use")
            assertEquals(freshBuild(src, shared), outputs(out))
        }
    }
}
