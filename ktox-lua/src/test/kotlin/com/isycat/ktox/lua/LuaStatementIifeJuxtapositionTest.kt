package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A statement that RENDERS starting with `(` — an IIFE — juxtaposes onto the previous line's
 * expression in lua: `self.f = name` + `(function() ... end)()` parses as ONE statement calling
 * the stored value (KTOX-ISSUES #279). PUC lua rejects the shape at parse time ("ambiguous
 * syntax"); luaj parses it silently and calls the field's VALUE at run time. EXECUTED under
 * luaj, the VM that hides it.
 */
class LuaStatementIifeJuxtapositionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-iife-juxtaposition").toFile()

    private fun probe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a paren-led statement at a block start emits no leading semicolon`() {
        // The first guard shipped a leading `;` — legal after any statement, but lua 5.1 REJECTS
        // it as the FIRST statement of a block ("unexpected symbol near ';'"), which the ENGINE's
        // VM reported live while the lenient luaj gate stayed green. The `do … end` wrap is
        // unambiguous and legal in every position; pin both the shape and that no emitted line
        // begins with `;`.
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file =
                    File(tempDir, "BlockStart.kt").apply {
                        writeText(
                            """
                            fun test(x: Any, flag: Boolean) {
                                if (flag) {
                                    with(x) {
                                        println("hi")
                                    }
                                }
                            }
                            """.trimIndent(),
                        )
                    }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        kotlin.test.assertTrue(lua.contains("do (function"), "the IIFE statement must wrap in do … end:\n$lua")
        kotlin.test.assertTrue(
            lua.lineSequence().none { it.trimStart().startsWith(";") },
            "no emitted line may begin with `;` — a 5.1 parse error at block starts:\n$lua",
        )
    }

    @Test
    fun `a guard after the last field store runs as its own statement`() {
        // The plain (un-annotated) statement `if` — always lowered as a real lua block; this
        // pins that the annotated fix did not disturb it.
        assertEquals(
            "fn/ok",
            probe(
                """
                class Holder(val scriptFile: String, val functionName: String) {
                    init {
                        if (functionName == "") {
                            error("unlowered ktFunction")
                        }
                    }
                }

                fun probe(): String {
                    val h = Holder("file.lua", "fn")
                    val guarded =
                        try {
                            Holder("file.lua", "")
                            "unguarded"
                        } catch (e: Exception) {
                            "ok"
                        }
                    return h.functionName + "/" + guarded
                }
                """,
            ),
        )
    }

    @Test
    fun `an annotated guard keeps its statement position`() {
        // The exact filed shape: `@Suppress(...)` wrapped the statement `if`, the annotated
        // dispatch arm dropped the statement position, and the base re-entered as an EXPRESSION
        // — an IIFE whose leading `(` juxtaposed onto `self.functionName = functionName`. The
        // field received the misparse's result; the guard never ran as a guard.
        val source =
            """
            class Holder(val scriptFile: String, val functionName: String) {
                init {
                    @Suppress("SENSELESS_COMPARISON")
                    if (scriptFile == null || functionName == null) {
                        error("unlowered ktFunction")
                    }
                }
            }

            fun probe(): String {
                val h = Holder("file.lua", "fn")
                return h.functionName
            }
            """
        assertEquals("fn", probe(source))
        // And the emission itself: the annotated statement lowers as the same real `if` block
        // the bare statement gets — no IIFE anywhere in this file.
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Emit.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        kotlin.test.assertFalse(lua.contains("(function()"), "the annotated guard must not lower to an IIFE:\n$lua")
    }
}
