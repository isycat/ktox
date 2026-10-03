package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A `sequence { }` builder in JS (core's SEQUENCE_BUILDER / SEQUENCE_YIELD): its block is a generator function, each
 * yield the generator's own, and a `forEach` that yields is the loop core writes it as. A JS generator yields only from
 * its own body, so a yield in any other lambda within the block fails the build, naming the shape - where Kotlin, which
 * inlines that lambda, would run it. The conformance corpus (sequencebuilders/) says the builders answer right.
 */
class JsSequenceBuilderShapeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-sequence-builder").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun `a builder's block is a generator and a yielding forEach its loop`() {
        val js =
            transpile(
                """
                fun probe(): List<Int> =
                    sequence {
                        yield(1)
                        listOf(2, 3).forEach { yield(it) }
                    }.toList()
                """,
            )
        assertTrue("function* (self)" in js, "the block is a generator:\n$js")
        assertTrue("(yield 1)" in js, "a yield is the generator's:\n$js")
        assertTrue(".forEach(" !in js, "the yielding forEach is its loop:\n$js")
    }

    @Test
    fun `a yield inside a lambda that is no loop fails the build`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    fun probe(): List<Int> =
                        sequence {
                            listOf(1, 2).map { yield(it) }
                        }.toList()
                    """,
                )
            }
        assertTrue("yields only from its own body" in failure.message.orEmpty(), failure.message)
    }
}
