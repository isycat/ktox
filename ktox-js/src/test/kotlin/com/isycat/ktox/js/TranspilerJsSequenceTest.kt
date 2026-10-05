package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * A program's Kotlin sequences are the runtime library's ([com.isycat.ktox.core.KtoxKotlinRuntime.libraryRoots]): the
 * frontend binds every `kotlin.sequences` call to the runtime's Kotlin, which JS emits as it emits any library's.
 *
 * Key invariants:
 * - A file that uses a sequence loads the runtime library's file for its side effect, as it loads ktox_lib.js, and
 *   calls its functions by their emitted names.
 * - Every root of a sequence is the library's, not just `asSequence`.
 * - A file without a sequence loads none of it.
 * - The hand-written sequence library (ktox_sequence.js) it replaced is never named.
 *
 * What the library's functions answer is the conformance corpus's to run (sequencecoverage/ and the rest).
 */
class TranspilerJsSequenceTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-seq-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `a file using sequences loads the runtime library and calls its functions`() {
        val js =
            transpileSource(
                """
                fun test(t: List<Int>): List<Int> = t.asSequence().filter { it > 1 }.map { it * 2 }.take(2).toList()
                """.trimIndent(),
            )
        assertContains(js, """import "./com/isycat/ktox/runtime/KtoxSequences.js";""")
        assertContains(js, "Iterable_N_ext_asSequence(t)")
        assertContains(js, "Sequence_N_ext_toList(")
        assertFalse(js.contains("KtoxSequence."), "the hand-written library is no more:\n$js")
        assertFalse(js.contains("ktox_sequence.js"), "the hand-written library is no more:\n$js")
    }

    @Test
    fun `every root of a sequence is the runtime library's, not just asSequence`() {
        val roots =
            listOf(
                "sequenceOf(1, 2, 3)" to "ktox_sequenceOf(",
                "emptySequence<Int>()" to "ktox_emptySequence(",
                "generateSequence(1) { it + 1 }" to "ktox_generateSequence_",
            )
        for ((root, emitted) in roots) {
            val js = transpileSource("fun test(): List<Int> = $root.take(2).toList()")
            assertContains(js, emitted, message = "`$root` is the library's:\n$js")
            assertContains(js, """import "./com/isycat/ktox/runtime/KtoxSequences.js";""", message = "`$root` loads the library:\n$js")
        }
    }

    @Test
    fun `a file without a sequence loads none of the runtime library`() {
        val js = transpileSource("fun test(t: List<Int>): List<Int> = t.filter { it > 0 }")
        assertFalse(js.contains("com/isycat/ktox/runtime"), "no sequence, no runtime library:\n$js")
        assertFalse(js.contains("ktox_sequence"), "no sequence, no runtime library:\n$js")
    }

    @Test
    fun `a sequence function given a callable reference is handed the function value`() {
        val js =
            transpileSource(
                """
                class Cat {
                    companion object {
                        fun isCute(cat: Cat): Boolean = true
                    }
                }
                fun test(): Boolean = sequenceOf(Cat()).all(Cat.Companion::isCute)
                """.trimIndent(),
            )
        assertContains(js, "Sequence_N_ext_all(")
        assertContains(js, "Cat.isCute")
        assertFalse(js.contains("Cat.Companion"), "the companion is not a runtime object:\n$js")
    }

    @Test
    fun `filter with callable reference emits filter with function value`() {
        val js =
            transpileSource(
                """
                class Cat {
                    companion object {
                        fun isCute(cat: Cat): Boolean = true
                    }
                }
                fun test(items: List<Cat>): List<Cat> = items.filter(Cat.Companion::isCute)
                """.trimIndent(),
            )
        assertContains(js, "items.filter(Cat.isCute)")
    }

    @Test
    fun `any with callable reference emits some with function value`() {
        val js =
            transpileSource(
                """
                class Cat {
                    companion object {
                        fun isCute(cat: Cat): Boolean = true
                    }
                }
                fun test(items: List<Cat>): Boolean = items.any(Cat.Companion::isCute)
                """.trimIndent(),
            )
        assertContains(js, "items.some(Cat.isCute)")
    }

    @Test
    fun `map with callable reference emits map with function value`() {
        val js =
            transpileSource(
                """
                fun toLen(s: String): Int = s.length
                fun test(items: List<String>): List<Int> = items.map(::toLen)
                """.trimIndent(),
            )
        assertContains(js, "items.map(toLen)")
    }
}
