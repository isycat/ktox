package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin's exception TYPES in a catch clause, EXECUTED on V8.
 *
 * Every Kotlin stdlib exception collapses onto the platform `Error` in this backend
 * (KOTLIN_EXCEPTION_TYPES), so a clause cannot tell one from another: with several clauses each tests
 * `__e instanceof Error` and the FIRST one wins whatever was thrown, and with a single clause the emission is a bare
 * `catch (e)` that takes everything. A clause then runs for an exception it does not name — output that loads, runs,
 * and takes the wrong branch with no signal.
 *
 * lua is the backend that gets this right: ktox_throw tags the error with its type name and its supertype set, and
 * ktox_exception_matches walks that chain, so a clause takes exactly what Kotlin says it takes.
 *
 * Each expected value is what the same Kotlin answers in this JVM.
 */
class JsExceptionTypingTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-exception-typing").toFile()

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
    fun `a catch clause does not take a Kotlin exception type it does not name`() {
        val kotlin =
            try {
                throw IllegalArgumentException("boom")
            } catch (e: IllegalStateException) {
                "ise"
            } catch (e: Exception) {
                "exception"
            }
        assertProbe(
            """
            fun probe(): String {
                return try {
                    throw IllegalArgumentException("boom")
                } catch (e: IllegalStateException) {
                    "ise"
                } catch (e: Exception) {
                    "exception"
                }
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a supertype clause still takes a subtype`() {
        val kotlin =
            try {
                throw NumberFormatException("nan")
            } catch (e: IllegalArgumentException) {
                "iae"
            } catch (e: Exception) {
                "exception"
            }
        assertProbe(
            """
            fun probe(): String {
                return try {
                    throw NumberFormatException("nan")
                } catch (e: IllegalArgumentException) {
                    "iae"
                } catch (e: Exception) {
                    "exception"
                }
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a single clause takes only what it names, and lets the rest through`() {
        // The most dangerous shape: with ONE clause this backend emits a bare `catch (e)` and no type test at all,
        // so a clause swallows an exception Kotlin lets propagate to the enclosing handler. The outer try is what
        // makes that observable from a probe that still returns normally.
        val kotlin =
            try {
                try {
                    throw IllegalStateException("x")
                } catch (e: NumberFormatException) {
                    "inner"
                }
            } catch (e: Exception) {
                "outer"
            }
        assertProbe(
            """
            fun probe(): String {
                return try {
                    try {
                        throw IllegalStateException("x")
                    } catch (e: NumberFormatException) {
                        "inner"
                    }
                } catch (e: Exception) {
                    "outer"
                }
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a user class extending an exception is still caught by its own name`() {
        // A user exception IS a real JS class extending Error, so this one works today. It is here to stay working:
        // whatever answers the stdlib types must not cost a program its own exception classes.
        val kotlin = "domain"
        assertProbe(
            """
            class DomainError(
                message: String,
            ) : RuntimeException(message)

            fun probe(): String {
                return try {
                    throw DomainError("d")
                } catch (e: DomainError) {
                    "domain"
                } catch (e: Exception) {
                    "other"
                }
            }
            """,
            kotlin,
        )
    }
}
