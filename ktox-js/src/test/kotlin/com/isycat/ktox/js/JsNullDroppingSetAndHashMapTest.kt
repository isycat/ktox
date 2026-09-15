package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `hashMapOf` and `setOfNotNull`, transpiled and EXECUTED on V8 against what the real Kotlin stdlib answers in this JVM.
 * Neither was in a factory registry, so each went out as a bare call to a global nothing defines (#234).
 */
class JsNullDroppingSetAndHashMapTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-factories").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun jsString(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun jsLiteral(v: Any?): String =
        when (v) {
            null -> "null"
            is String -> jsString(v)
            is Boolean, is Int -> v.toString()
            else -> error("no JS literal for ${v::class}")
        }

    private fun assertKotlinParity(
        cases: List<Pair<String, Any?>>,
        prelude: String = "",
    ) {
        val kotlin = prelude + "\n" + cases.mapIndexed { i, (expr, _) -> "fun case$i() = $expr" }.joinToString("\n\n")
        val js = transpile(kotlin)
        val checks =
            cases.mapIndexed { i, (expr, expected) ->
                "assert.deepStrictEqual(case$i() ?? null, ${jsLiteral(expected)}, ${jsString(expr)});"
            }.joinToString("\n")
        // The runtime first, as every JS target loads it: the structural dedupe is one of its helpers.
        val script =
            "\"use strict\";\nconst assert = require(\"node:assert/strict\");\n\n" + KtoxJsRuntime.all +
                "\n\n" + js + "\n\n" + checks + "\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "the emitted JS did not satisfy the Kotlin contract:\n${result.output}\n\n$script")
    }

    data class P(val n: Int)

    @Test
    fun `hashMapOf builds a map`() {
        assertKotlinParity(
            listOf(
                """hashMapOf("a" to 1, "b" to 2).size""" to hashMapOf("a" to 1, "b" to 2).size,
                """hashMapOf("a" to 1, "b" to 2)["b"]""" to hashMapOf("a" to 1, "b" to 2)["b"],
                """hashMapOf<String, Int>().isEmpty()""" to hashMapOf<String, Int>().isEmpty(),
                """run { val m = hashMapOf("a" to 1); m["c"] = 3; m.size }""" to
                    run {
                        val m = hashMapOf("a" to 1)
                        m["c"] = 3
                        m.size
                    },
                """hashMapOf("a" to 1, "a" to 2)["a"]""" to hashMapOf("a" to 1, "a" to 2)["a"],
            ),
        )
    }

    @Test
    fun `setOfNotNull drops the nulls and keeps one of each element`() {
        assertKotlinParity(
            listOf(
                """setOfNotNull(1, null, 2, 1).size""" to setOfNotNull(1, null, 2, 1).size,
                """setOfNotNull(null, 1).size""" to setOfNotNull(null, 1).size,
                """setOfNotNull<Int>(null).isEmpty()""" to setOfNotNull<Int>(null).isEmpty(),
                """setOfNotNull<Int>().size""" to setOfNotNull<Int>().size,
                """setOfNotNull("a", null, "b", "a").joinToString("|")""" to
                    setOfNotNull("a", null, "b", "a").joinToString("|"),
                """setOfNotNull(1, null, 2).contains(2)""" to setOfNotNull(1, null, 2).contains(2),
                """setOfNotNull(P(1), null, P(1)).size""" to setOfNotNull(P(1), null, P(1)).size,
            ),
            prelude = "data class P(val n: Int)",
        )
    }
}
