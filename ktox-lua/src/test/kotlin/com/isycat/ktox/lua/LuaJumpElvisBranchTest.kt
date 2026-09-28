package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A jump-elvis (`x ?: return`, `?: continue`, `?: return@label v`) where it only SOMETIMES runs, or where its value is
 * the value of its block, EXECUTED under LuaJ.
 *
 * Core lifts an expression-position jump-elvis into a `val` before its statement, which is only sound when the elvis
 * runs every time that statement does. An if-branch sits inside a PSI wrapper node the check never looked through, so
 * `val h = if (c) f(x) ?: return else 7` lifted `f(x) ?: return` above the whole `if`: `f` ran on the else path too,
 * and a null from it returned there (pocket2's PocketBoard.setPassive). A loop body without braces lifted out of the
 * loop in the same way.
 *
 * Separately, a jump-elvis that is the LAST statement of a block whose value is used — `xs.map { it ?: return@map 0 }`
 * — was rewritten as though its value were thrown away (`if (it == nil) return 0 end`), so the lambda answered nil for
 * every element that was not null.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaJumpElvisBranchTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-jump-elvis-branch").toFile()

    private val prelude =
        """
        var calls = 0

        fun f(x: Int?): Int? {
            calls++
            return x
        }

        fun half(n: Int): Int? = if (n % 2 == 0) n / 2 else null
        """.trimIndent()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(prelude + "\n\n" + source.trimIndent() + "\n") }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun runProbe(source: String): String {
        val lua = transpile(source)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        return runCatching { globals.get("probe").call().tojstring() }.getOrElse { "!! ${it.message}\n\n$lua" }
    }

    // The same functions, answered by this JVM's Kotlin.
    private var calls = 0

    private fun f(x: Int?): Int? {
        calls++
        return x
    }

    private fun half(n: Int): Int? = if (n % 2 == 0) n / 2 else null

    private fun ifBranch(
        c: Boolean,
        x: Int?,
    ): String {
        calls = 0
        val h = if (c) f(x) ?: return "ret/$calls" else 7
        return "$h/$calls"
    }

    private fun whenEntry(
        k: Int,
        x: Int?,
    ): String {
        calls = 0
        val h =
            when (k) {
                1 -> f(x) ?: return "ret/$calls"
                else -> 7
            }
        return "$h/$calls"
    }

    private fun statementIf(
        c: Boolean,
        x: Int?,
    ): String {
        calls = 0
        if (c) f(x) ?: return "ret/$calls" else calls += 10
        return "done/$calls"
    }

    @Test
    fun `an if-branch jump-elvis runs only on its own branch`() {
        val kotlin = ifBranch(true, 5) + "|" + ifBranch(true, null) + "|" + ifBranch(false, 5) + "|" + ifBranch(false, null)
        val lua =
            runProbe(
                """
                fun ifBranch(c: Boolean, x: Int?): String {
                    calls = 0
                    val h = if (c) f(x) ?: return "ret/" + calls else 7
                    return "" + h + "/" + calls
                }

                fun probe(): String =
                    ifBranch(true, 5) + "|" + ifBranch(true, null) + "|" + ifBranch(false, 5) + "|" + ifBranch(false, null)
                """,
            )
        assertEquals(kotlin, lua)
    }

    @Test
    fun `a when-entry jump-elvis runs only on its own entry`() {
        val kotlin = whenEntry(1, 5) + "|" + whenEntry(1, null) + "|" + whenEntry(2, 5) + "|" + whenEntry(2, null)
        val lua =
            runProbe(
                """
                fun whenEntry(k: Int, x: Int?): String {
                    calls = 0
                    val h = when (k) {
                        1 -> f(x) ?: return "ret/" + calls
                        else -> 7
                    }
                    return "" + h + "/" + calls
                }

                fun probe(): String =
                    whenEntry(1, 5) + "|" + whenEntry(1, null) + "|" + whenEntry(2, 5) + "|" + whenEntry(2, null)
                """,
            )
        assertEquals(kotlin, lua)
    }

    @Test
    fun `a statement if keeps its jump-elvis on its own branch`() {
        val kotlin = statementIf(true, 5) + "|" + statementIf(true, null) + "|" + statementIf(false, 5)
        val lua =
            runProbe(
                """
                fun statementIf(c: Boolean, x: Int?): String {
                    calls = 0
                    if (c) f(x) ?: return "ret/" + calls else calls += 10
                    return "done/" + calls
                }

                fun probe(): String = statementIf(true, 5) + "|" + statementIf(true, null) + "|" + statementIf(false, 5)
                """,
            )
        assertEquals(kotlin, lua)
    }

    @Test
    fun `a loop body without braces keeps its jump-elvis inside the loop`() {
        var total = 0
        for (x in listOf(1, 2, 3, 4)) total += half(x) ?: continue
        val kotlin = "" + total
        val lua =
            runProbe(
                """
                fun probe(): String {
                    var total = 0
                    for (x in listOf(1, 2, 3, 4)) total += half(x) ?: continue
                    return "" + total
                }
                """,
            )
        assertEquals(kotlin, lua)
    }

    @Test
    fun `a lambda's last-statement jump-elvis keeps its value`() {
        val kotlin =
            listOf(1, 2, 3).map { half(it) ?: return@map 0 }.joinToString(",") + "|" +
                listOf(2, 4).map { half(it) ?: throw IllegalStateException() }.joinToString(",")
        val lua =
            runProbe(
                """
                fun probe(): String =
                    listOf(1, 2, 3).map { half(it) ?: return@map 0 }.joinToString(",") + "|" +
                        listOf(2, 4).map { half(it) ?: throw IllegalStateException() }.joinToString(",")
                """,
            )
        assertEquals(kotlin, lua)
    }

    private fun safeArg(
        a: Int?,
        x: Int?,
    ): String {
        val h = a?.plus(f(x) ?: return "ret")
        return "" + h
    }

    private fun safeArgExpected(): String {
        calls = 0
        val first = safeArg(null, 5) + "/" + calls
        val second = safeArg(2, null) + "/" + calls
        val third = safeArg(2, 3) + "/" + calls
        return first + "|" + second + "|" + third
    }

    @Test
    fun `a jump-elvis in a safe call's argument runs only when the receiver is not null`() {
        assertEquals(safeArgExpected(), runProbe(
            """
            fun safeArg(a: Int?, x: Int?): String {
                val h = a?.plus(f(x) ?: return "ret")
                return "" + h
            }

            fun probe(): String {
                calls = 0
                val first = safeArg(null, 5) + "/" + calls
                val second = safeArg(2, null) + "/" + calls
                val third = safeArg(2, 3) + "/" + calls
                return first + "|" + second + "|" + third
            }
            """,
        ))
    }
}
