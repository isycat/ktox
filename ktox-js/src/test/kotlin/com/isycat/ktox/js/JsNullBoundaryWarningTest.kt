package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxDiagnostics
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The null-boundary warning is LUA'S: a JS array and a JS Map hold a real null, so there is no boundary and nothing
 * to say. The twin of LuaNullBoundaryWarningTest, run over the same sources, expecting silence - core stamps the
 * places for every target, and only a target that stores a sentinel for a null turns a stamp into a warning.
 */
class JsNullBoundaryWarningTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-null-boundary-warning").toFile()

    private fun warningsOf(source: String): List<String> {
        val warnings = mutableListOf<String>()
        val previous = KtoxDiagnostics.consumer
        KtoxDiagnostics.consumer = { warnings.add(it) }
        try {
            val transpiler = KotlinToJsTranspiler(useV8 = true)
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        } finally {
            KtoxDiagnostics.consumer = previous
        }
        return warnings.filter { "null" in it }
    }

    @Test
    fun `every shape lua warns about is silent here`() {
        assertEquals(
            emptyList(),
            warningsOf(
                """
                external fun engineTable(): Any

                external fun sendToEngine(name: String, data: Map<String, Any?>)

                fun probe(): Int {
                    val params = engineTable()
                    val radius = (params as Map<String, Float?>)["radius"] ?: 1f
                    val seen = (engineTable() as List<String?>).filterNotNull().size
                    sendToEngine("event", mapOf<String, String?>("k" to null))
                    return seen + radius.toInt()
                }
                """,
            ),
        )
    }
}
