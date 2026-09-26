package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The js face of CppSmartCastNullableTest: a nullable reference smart-cast to non-null, read where the non-null value is wanted, EXECUTED on V8. Every expected value is what
 * the same Kotlin answers in this JVM.
 */
class JsSmartCastNullableTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-smart-cast-nullable").toFile()

    private fun probe(source: String): String =
        runCatching {
            val transpiler = KotlinToJsTranspiler(useV8 = true)
            val js =
                try {
                    val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                    transpiler.transpile(file, allSourceFiles = listOf(file))
                } finally {
                    transpiler.close()
                }
            val result =
                V8TestEngine.run(
                    listOf("\"use strict\";", "var $ = { Msg: function () {} };", KtoxJsRuntime.all, js, "console.log(String(probe()));", "").joinToString(System.lineSeparator()),
                )
            if (result.exitCode == 0) result.output.trim() else "!! ${result.output.take(500)}\n--- js:\n$js"
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    private fun label(x: String?): String = if (x == null) "-" else x

    private fun ifExpressionProbe(): String = label(null) + "|" + label("v")

    private fun orDash(x: String?): String {
        if (x == null) return "-"
        return x
    }

    private fun returnProbe(): String = orDash(null) + "|" + orDash("v")

    private fun sizeOf(x: String?): Int = if (x != null) x.length else -1

    private fun memberProbe(): String = "" + sizeOf(null) + "|" + sizeOf("abc")

    private fun tagged(x: Int?): String = if (x != null) "n" + x else "none"

    private fun concatProbe(): String = tagged(null) + "|" + tagged(4)

    private class Box(val v: Int)

    private fun read(b: Box?): Int = if (b != null) b.v else -1

    private fun pointerProbe(): String = "" + read(null) + "|" + read(Box(3))

    @Test
    fun `the else branch of an if expression reads the narrowed value`() {
        assertEquals(
            ifExpressionProbe(),
            probe(
                """
                fun label(x: String?): String = if (x == null) "-" else x

                fun probe(): String = label(null) + "|" + label("v")
                """,
            ),
        )
    }

    @Test
    fun `a return after a null check reads the narrowed value`() {
        assertEquals(
            returnProbe(),
            probe(
                """
                fun orDash(x: String?): String {
                    if (x == null) return "-"
                    return x
                }

                fun probe(): String = orDash(null) + "|" + orDash("v")
                """,
            ),
        )
    }

    @Test
    fun `a member read after a null check reads the narrowed value`() {
        assertEquals(
            memberProbe(),
            probe(
                """
                fun sizeOf(x: String?): Int = if (x != null) x.length else -1

                fun probe(): String = "" + sizeOf(null) + "|" + sizeOf("abc")
                """,
            ),
        )
    }

    @Test
    fun `a concatenation after a null check reads the narrowed value`() {
        assertEquals(
            concatProbe(),
            probe(
                """
                fun tagged(x: Int?): String = if (x != null) "n" + x else "none"

                fun probe(): String = tagged(null) + "|" + tagged(4)
                """,
            ),
        )
    }

    @Test
    fun `a narrowed class reference is read as it is`() {
        assertEquals(
            pointerProbe(),
            probe(
                """
                class Box(val v: Int)

                fun read(b: Box?): Int = if (b != null) b.v else -1

                fun probe(): String = "" + read(null) + "|" + read(Box(3))
                """,
            ),
        )
    }
}
