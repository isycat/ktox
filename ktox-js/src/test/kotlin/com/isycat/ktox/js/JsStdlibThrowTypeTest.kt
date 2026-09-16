package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The throws the EMITTER writes itself, EXECUTED on V8, each caught by the Kotlin type it should be.
 *
 * `08629e58` gave Kotlin's exceptions their types back in this backend: a thrown stdlib exception carries its type
 * and supertype chain, and a catch clause type-matches against it. That fixed the throws lowered from Kotlin SOURCE
 * (`throw IllegalStateException(m)`), and the handful the emitter spells on its own behalf that were reachable from
 * a clause — `error`, the preconditions, `!!`, an unmatched `when`.
 *
 * It did not fix the rest of them, and leaving those was a real cost rather than a cosmetic one: while every clause
 * compiled to `instanceof Error`, a bare Error was taken by ALL of them, so nothing looked broken. Once clauses
 * type-match, a bare Error is one only `catch (e: Exception)` can take — so `catch (e: NoSuchElementException)`
 * around `xs.first()` on an empty list stopped catching. These are the collection and bounds faces of that.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
class JsStdlibThrowTypeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-stdlib-throw-type").toFile()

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
    fun `the empty-collection and negative-count throws carry the types Kotlin throws`() {
        // An INDEXED read past the end (`xs[5]`) is deliberately not here. It lowers through the array-access path
        // rather than the `get` call, and emits a bare `[1][5]` — `undefined` where Kotlin throws
        // IndexOutOfBoundsException. That is a silent WRONG ANSWER rather than an untyped throw, so it is a
        // different bug with a different shape, and it gets its own test.
        val kotlin = buildString {
            append(face { listOf<Int>().first() })
            append("/")
            append(face { listOf(1, 2).first { it > 5 } })
            append("/")
            append(face { listOf<Int>().reduce { a, b -> a + b } })
            append("/")
            append(face { listOf<Int>().maxOf { it } })
            append("/")
            append(face { listOf(1).take(-1) })
        }
        assertProbe(
            """
            fun face(block: () -> Unit): String =
                try {
                    block()
                    "no throw"
                } catch (e: NoSuchElementException) {
                    "NoSuchElementException"
                } catch (e: IllegalArgumentException) {
                    "IllegalArgumentException"
                } catch (e: IndexOutOfBoundsException) {
                    "IndexOutOfBoundsException"
                } catch (e: UnsupportedOperationException) {
                    "UnsupportedOperationException"
                } catch (e: Exception) {
                    "Exception"
                }

            fun probe(): String =
                face { listOf<Int>().first() } + "/" +
                    face { listOf(1, 2).first { it > 5 } } + "/" +
                    face { listOf<Int>().reduce { a, b -> a + b } } + "/" +
                    face { listOf<Int>().maxOf { it } } + "/" +
                    face { listOf(1).take(-1) }
            """,
            kotlin,
        )
    }

    @Test
    fun `the parsing, size and lookup throws carry the types Kotlin throws`() {
        // NumberFormatException is a SUBTYPE of IllegalArgumentException, so this chain names it FIRST. With the
        // other order both halves would agree on "IllegalArgumentException" for `"abc".toInt()` and the test would
        // prove nothing about the specific type.
        data class K(
            val v: Int,
        )

        val kotlin = buildString {
            append(parseFace { 'x'.digitToInt() })
            append("/")
            append(parseFace { 99.digitToChar() })
            append("/")
            append(parseFace { listOf(1, 2).chunked(0) })
            append("/")
            append(parseFace { listOf(1, 2).windowed(0) })
            append("/")
            append(parseFace { mapOf(K(1) to "a").getValue(K(2)) })
            append("/")
            append(parseFace { "nope".toBooleanStrict() })
            append("/")
            append(parseFace { "abc".toInt() })
        }
        assertProbe(
            """
            data class K(
                val v: Int,
            )

            fun parseFace(block: () -> Unit): String =
                try {
                    block()
                    "no throw"
                } catch (e: NumberFormatException) {
                    "NumberFormatException"
                } catch (e: NoSuchElementException) {
                    "NoSuchElementException"
                } catch (e: IllegalArgumentException) {
                    "IllegalArgumentException"
                } catch (e: Exception) {
                    "Exception"
                }

            fun probe(): String =
                parseFace { 'x'.digitToInt() } + "/" +
                    parseFace { 99.digitToChar() } + "/" +
                    parseFace { listOf(1, 2).chunked(0) } + "/" +
                    parseFace { listOf(1, 2).windowed(0) } + "/" +
                    parseFace { mapOf(K(1) to "a").getValue(K(2)) } + "/" +
                    parseFace { "nope".toBooleanStrict() } + "/" +
                    parseFace { "abc".toInt() }
            """,
            kotlin,
        )
    }

    /** The probe's `parseFace` chain, answered by this JVM's Kotlin — NumberFormatException before its supertype. */
    private fun parseFace(block: () -> Unit): String =
        try {
            block()
            "no throw"
        } catch (e: NumberFormatException) {
            "NumberFormatException"
        } catch (e: NoSuchElementException) {
            "NoSuchElementException"
        } catch (e: IllegalArgumentException) {
            "IllegalArgumentException"
        } catch (e: Exception) {
            "Exception"
        }

    /** The same faces the probe's `face` reports, answered by this JVM's Kotlin. */
    private fun face(block: () -> Unit): String =
        try {
            block()
            "no throw"
        } catch (e: NoSuchElementException) {
            "NoSuchElementException"
        } catch (e: IllegalArgumentException) {
            "IllegalArgumentException"
        } catch (e: IndexOutOfBoundsException) {
            "IndexOutOfBoundsException"
        } catch (e: UnsupportedOperationException) {
            "UnsupportedOperationException"
        } catch (e: Exception) {
            "Exception"
        }
}
