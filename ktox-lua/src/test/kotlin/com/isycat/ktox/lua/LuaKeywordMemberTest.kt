package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Members named with a Lua reserved word, EXECUTED under LuaJ.
 *
 * Kotlin allows a member to be named `end`, `then`, `or`, `repeat`; Lua's grammar does not let any of them follow a
 * `.` or a `:`. The declarations already escaped the name (`O["end"] = function(x) … end`), and the colon call did too
 * (`recv["or"](recv, …)`), but a DOT reference to an object's or companion's member was spelled bare — `O.end(1)` —
 * which is a syntax error the whole file dies of at load (pocket2, StandIns.kt).
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each owner is its own case.
 */
class LuaKeywordMemberTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-keyword-member").toFile()

    private object O {
        fun end(x: Int): Int = x + 1

        val then: Int = 5
    }

    private class C {
        fun or(x: Int): Int = x * 2

        val until: Int = 3

        companion object {
            fun repeat(x: Int): Int = x - 1

            val elseif: Int = 7
        }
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

    @Test
    fun `an object's keyword-named members are reachable`() {
        assertEquals(
            "" + O.end(1) + "," + O.then,
            runProbe(
                """
                object O {
                    fun end(x: Int): Int = x + 1
                    val then: Int = 5
                }

                fun probe(): String = "" + O.end(1) + "," + O.then
                """,
            ),
        )
    }

    @Test
    fun `a class's keyword-named members are reachable`() {
        assertEquals(
            "" + C().or(4) + "," + C().until,
            runProbe(
                """
                class C {
                    fun or(x: Int): Int = x * 2
                    val until: Int = 3
                }

                fun probe(): String = "" + C().or(4) + "," + C().until
                """,
            ),
        )
    }

    private data class D(
        val end: Int,
        var then: Int,
    ) {
        fun bump(): Int {
            then += end
            return then
        }
    }

    private fun dataShapes(): String {
        val d = D(1, 2)
        val (a, b) = d
        val maybe: D? = d
        val safeEnd = maybe?.end ?: 0
        return "" + (d == D(1, 2)) + "," + d.copy(then = 5).then + "," + a + b + "," + d.bump() + "," + safeEnd
    }

    @Test
    fun `a data class's keyword-named properties work through every generated member`() {
        // equality, copy, componentN, a compound write, a bare read inside the class, and a safe-call read (bound first:
        // a safe-call read at the end of a string concatenation is a separate lua bug, pinned on its own).
        assertEquals(
            dataShapes(),
            runProbe(
                """
                data class D(val end: Int, var then: Int) {
                    fun bump(): Int {
                        then += end
                        return then
                    }
                }

                fun probe(): String {
                    val d = D(1, 2)
                    val (a, b) = d
                    val maybe: D? = d
                    val safeEnd = maybe?.end ?: 0
                    return "" + (d == D(1, 2)) + "," + d.copy(then = 5).then + "," + a + b + "," + d.bump() + "," + safeEnd
                }
                """,
            ),
        )
    }

    private fun localShapes(end: Int): String {
        val then = end + 1
        val (or, and) = Pair(then, end)
        return "" + then + "," + listOf(1, 2).map { until -> until + or }.joinToString("|") + "," + and
    }

    @Test
    fun `keyword-named locals and parameters are renamed consistently`() {
        // A local or parameter has no bracket form in Lua — `function f(end)` does not load — so core renames it for
        // every target, and every reference with it.
        assertEquals(
            localShapes(4),
            runProbe(
                """
                fun localShapes(end: Int): String {
                    val then = end + 1
                    val (or, and) = Pair(then, end)
                    return "" + then + "," + listOf(1, 2).map { until -> until + or }.joinToString("|") + "," + and
                }

                fun probe(): String = localShapes(4)
                """,
            ),
        )
    }

    @Test
    fun `a companion's keyword-named members are reachable`() {
        assertEquals(
            "" + C.repeat(9) + "," + C.elseif,
            runProbe(
                """
                class C {
                    companion object {
                        fun repeat(x: Int): Int = x - 1
                        val elseif: Int = 7
                    }
                }

                fun probe(): String = "" + C.repeat(9) + "," + C.elseif
                """,
            ),
        )
    }

    private interface Greeter {
        fun then(): String

        val end: Int

        fun until(x: Int): Int = x * 2
    }

    private class G : Greeter {
        override fun then(): String = "hi"

        override val end: Int = 7
    }

    @Test
    fun `an interface's keyword-named members are declared, defaulted and reached through an implementor`() {
        // The interface's abstract stubs are declared too, and `function Greeter:then() end` is a syntax error the
        // whole file died of at load - the implementor's own `G["then"]` never got the chance to be right.
        val g: Greeter = G()
        assertEquals(
            g.then() + "|" + g.end + "|" + g.until(4),
            runProbe(
                """
                interface Greeter {
                    fun then(): String

                    val end: Int

                    fun until(x: Int): Int = x * 2
                }

                class G : Greeter {
                    override fun then(): String = "hi"

                    override val end: Int = 7
                }

                fun probe(): String {
                    val g: Greeter = G()
                    return g.then() + "|" + g.end + "|" + g.until(4)
                }
                """,
            ),
        )
    }
}
