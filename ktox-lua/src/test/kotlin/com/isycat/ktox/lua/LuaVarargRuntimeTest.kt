package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * The RUNTIME contract of TRAILING VARARG parameters, end to end: transpiled and executed under
 * LuaJ. Top-level functions, functions with leading regular params, and MEMBER functions — the
 * consumer shape is a DSL member like `fun requires(vararg quests: QuestDef)`, where downstream
 * code (questkit) previously hand-rolled `q1..q6` nullable slots because this was unproven.
 */
class LuaVarargRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-vararg-runtime").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun runCases(
        prelude: String,
        cases: List<Pair<String, String>>,
    ): String {
        val kotlin =
            prelude + "\n" +
                cases.mapIndexed { i, (expr, _) -> "fun case$i() = $expr" }.joinToString("\n\n")
        val lua = transpile(kotlin)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        for ((i, case) in cases.withIndex()) {
            val (expr, expected) = case
            val actual =
                runCatching { globals.load("return tostring(case$i())", "case.lua").call().tojstring() }
                    .getOrElse { "!! ${it.message}" }
            assertEquals(expected, actual, "`$expr` answered wrong\n\n$lua")
        }
        return lua
    }

    @Test
    fun `trailing vararg collects, iterates, sizes and empties — top-level and member`() {
        val lua =
            runCases(
                prelude =
                    """
                    fun sum(vararg xs: Int): Int {
                        var total = 0
                        xs.forEach { total += it }
                        return total
                    }

                    fun labels(prefix: String, vararg names: String): String = prefix + names.joinToString(",")

                    class Graph {
                        val seen = mutableListOf<String>()

                        fun requires(vararg quests: String): Int {
                            quests.forEach { seen.add(it) }
                            return quests.size
                        }
                    }

                    fun memberCase(): String {
                        val g = Graph()
                        g.requires("a", "b", "c")
                        g.requires()
                        return g.seen.joinToString("|") + "#" + g.requires("z")
                    }
                    """.trimIndent(),
                cases =
                    listOf(
                        "sum(1, 2, 3, 4)" to "10",
                        "sum()" to "0",
                        "labels(\"q:\", \"x\", \"y\")" to "q:x,y",
                        "labels(\"q:\")" to "q:",
                        "memberCase()" to "a|b|c#1",
                    ),
            )
        // The signature carries lua's own trailing `...`, gathered once at the top of the body.
        assertContains(lua, "function Graph:requires(...)")
        assertContains(lua, "local quests = {...}")
    }
}
