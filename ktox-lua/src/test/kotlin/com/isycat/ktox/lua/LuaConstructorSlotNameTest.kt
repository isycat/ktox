package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A constructor `val`/`var` parameter named with a Lua reserved word, EXECUTED under LuaJ.
 *
 * The parameter declares a property, which keeps its name, so core does not rename it; the lua emitter spells the
 * constructor's parameter SLOT itself (`function D:new(end_)`). That spelling must not be a name the constructor also
 * sees: another parameter, or a top-level declaration the class body reads.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaConstructorSlotNameTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-ctor-slot").toFile()

    private data class D(
        val end: Int,
        val end_: Int,
    )

    private class E(
        val then: Int,
    ) {
        val s = thenUnderscore * 10 + then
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
            globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message}\n\n$lua" }
    }

    private class G(
        val end: Int,
        val then: Int = end + 1,
    ) {
        val twice = end * 2
        var total = 0

        init {
            total += end + then
        }
    }

    @Test
    fun `a keyword-named constructor property is read inside the constructor`() {
        assertEquals(
            G(3).let { g -> "" + g.twice + "," + g.total + "," + g.then },
            runProbe(
                """
                class G(val end: Int, val then: Int = end + 1) {
                    val twice = end * 2
                    var total = 0

                    init {
                        total += end + then
                    }
                }

                fun probe(): String = G(3).let { g -> "" + g.twice + "," + g.total + "," + g.then }
                """,
            ),
        )
    }

    @Test
    fun `a parameter spelled like the respelling keeps its own value`() {
        assertEquals(
            D(1, 2).let { d -> "" + d.end + "," + d.end_ + "|" + d.copy(end = 3) + "|" + d },
            runProbe(
                """
                data class D(val end: Int, val end_: Int)

                fun probe(): String {
                    val d = D(1, 2)
                    return "" + d.end + "," + d.end_ + "|" + d.copy(end = 3) + "|" + d
                }
                """,
            ),
        )
    }

    @Test
    fun `a top-level name spelled like the respelling is still read`() {
        assertEquals(
            "" + E(1).s + "," + E(1).then,
            runProbe(
                """
                val then_ = 9

                class E(val then: Int) {
                    val s = then_ * 10 + then
                }

                fun probe(): String = "" + E(1).s + "," + E(1).then
                """,
            ),
        )
    }
}

private const val thenUnderscore = 9
