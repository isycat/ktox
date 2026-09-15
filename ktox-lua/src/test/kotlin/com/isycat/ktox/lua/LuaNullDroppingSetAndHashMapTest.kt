package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `hashMapOf` and `setOfNotNull`, transpiled and EXECUTED under LuaJ against what the real Kotlin stdlib answers in this
 * JVM. Neither was in a factory registry, so each went out as a bare call to a global nothing defines (#234).
 */
class LuaNullDroppingSetAndHashMapTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-factories").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun assertKotlinParity(
        cases: List<Pair<String, Any?>>,
        prelude: String = "",
    ) {
        val kotlin = prelude + "\n" + cases.mapIndexed { i, (expr, _) -> "fun case$i() = $expr" }.joinToString("\n\n")
        val lua = transpile(kotlin)
        val globals = JsePlatform.standardGlobals()
        globals.load(LuaTimeLimit())
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        for ((i, case) in cases.withIndex()) {
            val (expr, kotlinAnswer) = case
            val actual =
                runCatching { globals.load("return tostring(case$i())", "case.lua").call().tojstring() }
                    .getOrElse { "!! ${it.message}" }
            assertEquals(kotlinAnswer.toString(), actual, "`$expr` must answer what Kotlin answers\n\n$lua")
        }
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
