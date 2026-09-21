package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxDiagnostics
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The transpiler WARNS where a collection that can hold a null meets code ktox does not emit.
 *
 * A lua table cannot hold a nil, so a null element is ktox's own sentinel (docs/known-limitations.md, "The target's
 * own limits"). Inside the emitted program that is complete; at its edge it is blind, and nothing at run time says
 * so - a table the engine built and a table ktox built look exactly alike. So the author is told at transpile time,
 * at the line, in a normal build and under `dev` alike ([KtoxDiagnostics] goes through KtoxLog, which the dev
 * runtime's console is a sink of).
 *
 * Three shapes warn: a cast that ASSERTS nulls into a table (`params as Map<String, Float?>`), a `filterNotNull`
 * that SEEKS nulls in a table that came in through such a cast or a native call, and a collection that can hold a
 * null HANDED to a native call. `@Suppress("UNCHECKED_CAST")` accepts the cast as deliberate, as it does an opaque
 * `as?`. JsNullBoundaryWarningTest runs the same sources and expects SILENCE: a JS array holds a real null.
 */
class LuaNullBoundaryWarningTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-null-boundary-warning").toFile()

    private fun warningsOf(source: String): List<String> {
        val warnings = mutableListOf<String>()
        val previous = KtoxDiagnostics.consumer
        KtoxDiagnostics.consumer = { warnings.add(it) }
        try {
            val transpiler = KotlinToLuaTranspiler()
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        } finally {
            KtoxDiagnostics.consumer = previous
        }
        return warnings.filter { "ktox-lua:" in it }
    }

    @Test
    fun `a cast that asserts nulls into a table warns, once, at the line`() {
        val warnings =
            warningsOf(
                """
                external fun engineTable(): Any

                fun probe(): Float {
                    val params = engineTable()
                    val radius = (params as Map<String, Float?>)["radius"] ?: 1f
                    return radius
                }
                """,
            )
        assertEquals(1, warnings.size, warnings.joinToString("\n"))
        val warning = warnings.single()
        assertTrue("says a table holds nulls" in warning, warning)
        assertTrue("Test.kt:5:" in warning, warning)
    }

    @Test
    fun `a suppressed cast is accepted as deliberate`() {
        val warnings =
            warningsOf(
                """
                external fun engineTable(): Any

                fun probe(): Float {
                    val params = engineTable()
                    @Suppress("UNCHECKED_CAST")
                    val radius = (params as Map<String, Float?>)["radius"] ?: 1f
                    return radius
                }
                """,
            )
        assertEquals(emptyList(), warnings)
    }

    @Test
    fun `filterNotNull on a table that came in through a cast warns about seeking`() {
        val warnings =
            warningsOf(
                """
                external fun engineTable(): Any

                fun probe(): Int = (engineTable() as List<String?>).filterNotNull().size
                """,
            )
        assertEquals(2, warnings.size, warnings.joinToString("\n"))
        assertTrue(warnings.any { "says a table holds nulls" in it }, warnings.joinToString("\n"))
        assertTrue(warnings.any { "looks for nulls in a table" in it }, warnings.joinToString("\n"))
    }

    @Test
    fun `filterNotNull on ktox's own list is silent, because the nulls are there`() {
        val warnings =
            warningsOf(
                """
                fun probe(): Int {
                    val xs: List<String?> = listOf("a", null, "b")
                    return xs.filterNotNull().size + listOfNotNull("x", null).size + xs.mapNotNull { it }.size
                }
                """,
            )
        assertEquals(emptyList(), warnings)
    }

    @Test
    fun `a collection that can hold a null handed to a native call warns`() {
        val warnings =
            warningsOf(
                """
                external fun sendToEngine(name: String, data: Map<String, Any?>)

                fun probe() {
                    val data = mapOf<String, String?>("k" to null)
                    sendToEngine("event", data)
                    sendToEngine("plain", mapOf("k" to "v"))
                }
                """,
            )
        assertEquals(1, warnings.size, warnings.joinToString("\n"))
        val warning = warnings.single()
        assertTrue("handed to a native call" in warning, warning)
        assertTrue("Test.kt:5:" in warning, warning)
    }
}
