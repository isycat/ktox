package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A compound assignment reads its target BEFORE the elvis lifted out of its right side, EXECUTED under LuaJ.
 *
 * Kotlin reads the target first: `total += side() ?: return` takes `total`, then runs `side()`, then stores the sum.
 * Core lifts the jump-elvis into a statement of its own above, because no target can return from inside an
 * expression - and the target was still being read after it, so a `side()` that changes `total` was counted twice.
 * Every value was a number and nothing threw; the answer was just wrong. Js/CppCompoundElvisOrderTest run the same
 * shape.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaCompoundElvisOrderTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-compound-elvis").toFile()

    private var total = 0

    private fun side(): Int? {
        total += 10
        return 3
    }

    private fun accumulate(): String {
        total = 0
        total += side() ?: return "jumped"
        return "$total"
    }

    private fun runProbe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message} // $lua" }
    }

    @Test
    fun `a compound assignment reads its target before the lifted elvis`() {
        assertEquals(
            accumulate(),
            runProbe(
                """
                var total = 0

                fun side(): Int? {
                    total += 10
                    return 3
                }

                fun accumulate(): String {
                    total = 0
                    total += side() ?: return "jumped"
                    return "${'$'}total"
                }

                fun probe(): String = accumulate()
                """,
            ),
        )
    }
}
