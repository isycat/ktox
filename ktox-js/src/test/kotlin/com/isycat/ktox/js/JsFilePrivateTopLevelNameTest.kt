package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * The JS twin of ktox-lua's FilePrivateTopLevelNameTest. panorama loads every emitted file into ONE
 * global scope exactly as lua does, so pocket2 KTOX-ISSUES #222 (two files each declaring their own
 * `private const val`) and #236 (both files then READING one of them) reproduce here byte-for-byte —
 * which is why the decision belongs to ktox-core resolution and this suite only checks the rendering.
 */
class JsFilePrivateTopLevelNameTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-file-private-name-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileAll(vararg sources: Pair<String, String>): List<String> {
        val files = sources.map { (name, text) -> File(tempDir, name).apply { writeText(text.trimIndent()) } }
        return files.map { transpiler.transpile(it, allSourceFiles = files) }
    }

    /** Runs every emitted chunk in ONE node scope (as panorama does) with [checks] appended. */
    private fun runNode(
        chunks: List<String>,
        checks: String,
    ) {
        // ONE scope, as panorama loads: the runtime file first, then every chunk, with the module
        // target's own `import "./ktox_lib.js"` lines dropped — a module directive inside a
        // concatenated script makes node read the whole file as ESM, where `require` does not exist.
        val body =
            chunks.joinToString("\n\n") { chunk ->
                chunk.lineSequence().filterNot { it.trim() == "import \"./ktox_lib.js\";" }.joinToString("\n")
            }
        val script =
            "\"use strict\";\nconst assert = require(\"node:assert/strict\");\n\n" +
                KtoxJsRuntime.lib + "\n\n" + body + "\n\n" + checks + "\n"
        val scriptFile = File(tempDir, "runtime-check.js").apply { writeText(script) }
        val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "the emitted JS did not satisfy the Kotlin contract:\n$output\n\n$script")
    }

    @Test
    fun `two files may each declare their own private top-level constant, and each reads its own`() {
        val (a, b) =
            transpileAll(
                "ToastView.kt" to
                    """
                    package p

                    private const val PORTRAIT_TALLNESS = 1.7

                    class ToastView {
                        fun scale(): Double = 1.0 / PORTRAIT_TALLNESS
                    }
                    """,
                "PlayerEndGameSummary.kt" to
                    """
                    package p

                    private const val PORTRAIT_TALLNESS = 2.5

                    class PlayerEndGameSummary {
                        fun scale(): Double = 1.0 / PORTRAIT_TALLNESS
                    }
                    """,
            )

        // Two `const PORTRAIT_TALLNESS` in one panorama scope is a redeclaration, so #222 scopes the
        // declaration by file.
        assertContains(a, "PORTRAIT_TALLNESS__ToastView")
        assertContains(b, "PORTRAIT_TALLNESS__PlayerEndGameSummary")

        // #236: the READ must name the reading file's own constant. It named whichever file the
        // source list enumerated first, so the end-game summary silently used the toast's number.
        assertFalse(b.contains("PORTRAIT_TALLNESS__ToastView"), "#236: the summary reads the toast's constant:\n$b")
        assertFalse(a.contains("PORTRAIT_TALLNESS__PlayerEndGameSummary"), "#236: the toast reads the summary's constant:\n$a")
    }

    @Test
    fun `each file's private constant answers its OWN value under node`() {
        val chunks =
            transpileAll(
                "ToastView.kt" to
                    """
                    package p

                    private const val PORTRAIT_TALLNESS = 1.7

                    class ToastView {
                        fun scale(): Double = PORTRAIT_TALLNESS
                    }
                    """,
                "PlayerEndGameSummary.kt" to
                    """
                    package p

                    private const val PORTRAIT_TALLNESS = 2.5

                    class PlayerEndGameSummary {
                        fun scale(): Double = PORTRAIT_TALLNESS
                    }
                    """,
            )

        runNode(
            chunks,
            """
            assert.equal(new ToastView().scale(), 1.7);
            assert.equal(new PlayerEndGameSummary().scale(), 2.5);
            """.trimIndent(),
        )
    }

    @Test
    fun `two files may each declare their own private top-level function, and each calls its own`() {
        val (a, b) =
            transpileAll(
                "Left.kt" to
                    """
                    package p

                    private fun helper(): Int = 1

                    fun leftCalls(): Int = helper()
                    """,
                "Right.kt" to
                    """
                    package p

                    private fun helper(): Int = 2

                    fun rightCalls(): Int = helper()
                    """,
            )

        assertContains(a, "helper__Left")
        assertContains(b, "helper__Right")
        assertFalse(b.contains("helper__Left"), "#236: Right calls Left's helper:\n$b")
        assertFalse(a.contains("helper__Right"), "#236: Left calls Right's helper:\n$a")
        runNode(
            listOf(a, b),
            """
            assert.equal(leftCalls(), 1);
            assert.equal(rightCalls(), 2);
            """.trimIndent(),
        )
    }

    @Test
    fun `a private declaration does not shadow the PUBLIC one another file declares`() {
        // The same mechanism seen from a third file: the index's winner for `helper` was the private
        // one in Hidden.kt, so Caller.kt — which can only ever mean the public one — emitted a call to
        // `helper__Hidden`, undefined in panorama's shared scope.
        val chunks =
            transpileAll(
                "Hidden.kt" to
                    """
                    package p

                    private fun helper(): Int = 1

                    fun hiddenCalls(): Int = helper()
                    """,
                "Shared.kt" to
                    """
                    package p

                    fun helper(): Int = 2
                    """,
                "Caller.kt" to
                    """
                    package p

                    fun callerCalls(): Int = helper()
                    """,
            )

        runNode(
            chunks,
            """
            assert.equal(hiddenCalls(), 1);
            assert.equal(callerCalls(), 2);
            """.trimIndent(),
        )
    }

    @Test
    fun `the reading file decides, not the order of the source list`() {
        val forward =
            transpileAll(
                "Left.kt" to
                    """
                    package p

                    private fun helper(): Int = 1

                    fun leftCalls(): Int = helper()
                    """,
                "Right.kt" to
                    """
                    package p

                    private fun helper(): Int = 2

                    fun rightCalls(): Int = helper()
                    """,
            )
        val reversed =
            transpileAll(
                "Right.kt" to
                    """
                    package p

                    private fun helper(): Int = 2

                    fun rightCalls(): Int = helper()
                    """,
                "Left.kt" to
                    """
                    package p

                    private fun helper(): Int = 1

                    fun leftCalls(): Int = helper()
                    """,
            )
        assertEquals(forward[0], reversed[1], "Left must transpile the same whichever end of the list it sits at")
        assertEquals(forward[1], reversed[0], "Right must transpile the same whichever end of the list it sits at")
    }
}
