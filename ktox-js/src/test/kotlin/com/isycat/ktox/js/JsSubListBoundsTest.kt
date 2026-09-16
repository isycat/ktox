package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin's `subList` and `copyOfRange` BOUNDS, EXECUTED on V8.
 *
 * Both lower to a bare `Array.prototype.slice` in this backend (`subList` at JsExpressionTranspiler's `"subList"` arm,
 * `copyOfRange` at its own), and `slice` CLAMPS: `xs.subList(0, 9)` on a three-element list answers the whole list,
 * `xs.subList(-1, 2)` answers from the front, and `xs.subList(3, 1)` answers empty — output that runs and answers a
 * slice where Kotlin reports the bad bound. In panorama that is a silently short array rather than a failure.
 *
 * The other two backends already report it, and this test holds js to the same contract:
 *   - lua's `ktox_subList` (ktox-lib.lua) throws;
 *   - cpp's `ktox::subList` throws, pinned by CppSubListBoundsTest.
 *
 * Kotlin's faces differ and the chain below names them in a fixed order on BOTH sides: for `subList` an endpoint
 * outside the list is an IndexOutOfBoundsException and `from > to` an IllegalArgumentException. `copyOfRange` is NOT
 * the same contract, although it looked like one: Kotlin/JVM checks its end first, then its order, then a negative
 * start, which it reports as an ArrayIndexOutOfBoundsException — so `copyOfRange(-1, -2)` is the
 * IllegalArgumentException, and `copyOfRange(-1, 2)` is caught by a clause naming the ArrayIndexOutOfBoundsException.
 * The subtype is named first in the chain so the two halves agree on which one was thrown.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 *
 * Only the BOUNDS are pinned here. Kotlin's subList is also a write-through VIEW of the backing list and every ktox
 * backend answers a COPY; that deviation is shared by all three, so it is not this backend's to decide alone.
 */
class JsSubListBoundsTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-sublist-bounds").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.all + "\n" + js + "\n" +
                "console.log(String(probe()));\n"
        val result = V8TestEngine.run(script)
        val output = result.output.trim()
        assertEquals(0, result.exitCode, "V8 failed:\n$output\n\n$js")
        assertEquals(expected, output, "probe() on V8:\n$js")
    }

    @Test
    fun `subList reports a range the list does not hold instead of answering a slice`() {
        val kotlin = buildString {
            append(boundsFace { listOf(1, 2, 3).subList(1, 3) })
            append("/")
            append(boundsFace { listOf(1, 2, 3).subList(0, 9) })
            append("/")
            append(boundsFace { listOf(1, 2, 3).subList(3, 1) })
            append("/")
            append(boundsFace { listOf(1, 2, 3).subList(-1, 2) })
        }
        assertProbe(
            """
            fun boundsFace(block: () -> Unit): String =
                try {
                    block()
                    "no throw"
                } catch (e: ArrayIndexOutOfBoundsException) {
                    "ArrayIndexOutOfBoundsException"
                } catch (e: IllegalArgumentException) {
                    "IllegalArgumentException"
                } catch (e: IndexOutOfBoundsException) {
                    "IndexOutOfBoundsException"
                } catch (e: Exception) {
                    "Exception"
                }

            fun probe(): String =
                boundsFace { listOf(1, 2, 3).subList(1, 3) } + "/" +
                    boundsFace { listOf(1, 2, 3).subList(0, 9) } + "/" +
                    boundsFace { listOf(1, 2, 3).subList(3, 1) } + "/" +
                    boundsFace { listOf(1, 2, 3).subList(-1, 2) }
            """,
            kotlin,
        )
    }

    @Test
    fun `copyOfRange checks its end, then its order, then a negative start`() {
        val kotlin = buildString {
            append(boundsFace { intArrayOf(1, 2, 3).copyOfRange(1, 3) })
            append("/")
            append(boundsFace { intArrayOf(1, 2, 3).copyOfRange(0, 9) })
            append("/")
            append(boundsFace { intArrayOf(1, 2, 3).copyOfRange(3, 1) })
            append("/")
            append(boundsFace { intArrayOf(1, 2, 3).copyOfRange(-1, 2) })
            append("/")
            append(boundsFace { intArrayOf(1, 2, 3).copyOfRange(-1, -2) })
        }
        assertProbe(
            """
            fun boundsFace(block: () -> Unit): String =
                try {
                    block()
                    "no throw"
                } catch (e: ArrayIndexOutOfBoundsException) {
                    "ArrayIndexOutOfBoundsException"
                } catch (e: IllegalArgumentException) {
                    "IllegalArgumentException"
                } catch (e: IndexOutOfBoundsException) {
                    "IndexOutOfBoundsException"
                } catch (e: Exception) {
                    "Exception"
                }

            fun probe(): String =
                boundsFace { intArrayOf(1, 2, 3).copyOfRange(1, 3) } + "/" +
                    boundsFace { intArrayOf(1, 2, 3).copyOfRange(0, 9) } + "/" +
                    boundsFace { intArrayOf(1, 2, 3).copyOfRange(3, 1) } + "/" +
                    boundsFace { intArrayOf(1, 2, 3).copyOfRange(-1, 2) } + "/" +
                    boundsFace { intArrayOf(1, 2, 3).copyOfRange(-1, -2) }
            """,
            kotlin,
        )
    }

    @Test
    fun `an in-range slice still answers the same elements`() {
        val xs = listOf(1, 2, 3, 4)
        val kotlin = xs.subList(1, 3).joinToString(",") + "|" + xs.subList(1, 3).size
        assertProbe(
            """
            fun probe(): String {
                val xs = listOf(1, 2, 3, 4)
                return xs.subList(1, 3).joinToString(",") + "|" + xs.subList(1, 3).size
            }
            """,
            kotlin,
        )
    }

    /** The same faces the probe's `boundsFace` reports, answered by this JVM's Kotlin. */
    private fun boundsFace(block: () -> Unit): String =
        try {
            block()
            "no throw"
        } catch (e: ArrayIndexOutOfBoundsException) {
            "ArrayIndexOutOfBoundsException"
        } catch (e: IllegalArgumentException) {
            "IllegalArgumentException"
        } catch (e: IndexOutOfBoundsException) {
            "IndexOutOfBoundsException"
        } catch (e: Exception) {
            "Exception"
        }
}
