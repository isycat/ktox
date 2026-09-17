package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `let`, `also` and `apply` on a receiver that is a TEMPORARY, EXECUTED under LuaJ.
 *
 * The C++ twin (CppScopeTemporaryTest) is where these shapes failed to compile; this pins the same shapes here.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaScopeTemporaryTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-scope-temporary").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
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
        val actual =
            runCatching {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, "Test.lua").call()
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message} // $lua" }
        assertEquals(expected, actual)
    }

    private class G(
        val n: Int,
    ) {
        var total = n
    }

    @Test
    fun `let on a constructed object`() {
        assertProbe(
            """
            class G(val n: Int) {
                var total = n
            }

            fun probe(): String = "" + G(3).let { it.n * 2 }
            """,
            "" + G(3).let { it.n * 2 },
        )
    }

    @Test
    fun `let on a list literal and on an arithmetic result`() {
        assertProbe(
            """
            fun probe(): String = "" + listOf(1, 2, 3).let { it.size } + "," + (4 + 5).let { it * 2 }
            """,
            "" + listOf(1, 2, 3).let { it.size } + "," + (4 + 5).let { it * 2 },
        )
    }

    @Test
    fun `also on a constructed object answers that object`() {
        assertProbe(
            """
            class G(val n: Int) {
                var total = n
            }

            fun probe(): String {
                val g = G(3).also { it.total += 10 }
                return "" + g.total + "," + g.n
            }
            """,
            G(3).also { it.total += 10 }.let { g -> "" + g.total + "," + g.n },
        )
    }

    @Test
    fun `apply on a constructed object and on a list literal`() {
        assertProbe(
            """
            class G(val n: Int) {
                var total = n
            }

            fun probe(): String {
                val g = G(3).apply { total += 20 }
                val items = mutableListOf(1).apply { add(2) }
                return "" + g.total + "," + items.size
            }
            """,
            "" + G(3).apply { total += 20 }.total + "," + mutableListOf(1).apply { add(2) }.size,
        )
    }

    @Test
    fun `the same calls on a variable still reach the variable`() {
        assertProbe(
            """
            class G(val n: Int) {
                var total = n
            }

            fun probe(): String {
                val g = G(1)
                val doubled = g.let { it.n * 2 }
                g.also { it.total += 5 }
                g.apply { total += 7 }
                return "" + doubled + "," + g.total
            }
            """,
            G(1).let { g ->
                val doubled = g.let { it.n * 2 }
                g.also { it.total += 5 }
                g.apply { total += 7 }
                "" + doubled + "," + g.total
            },
        )
    }
}
