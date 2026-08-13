package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `by lazy` computes on FIRST READ, once, and every read answers that value.
 *
 * EXECUTED, because the accessor emitting correctly proves nothing: the defect was at the READ site,
 * which never called it. A read answered the untouched backing field — nil, forever, with the lazy
 * body never running and nothing raised. Asserting the accessor TEXT exists cannot see that.
 */
class LuaLazyPropertyTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-lazy").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun probe(lua: String): String {
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a member lazy answers its value, and computes it once`() {
        val lua =
            transpile(
                """
                var evaluations = 0

                fun compute(): Int {
                    evaluations += 1
                    return 42
                }

                class Holder {
                    val value: Int by lazy { compute() }
                }

                fun probe(): String {
                    val holder = Holder()
                    return "${'$'}{holder.value}/${'$'}{holder.value}/${'$'}evaluations"
                }
                """,
            )

        assertEquals("42/42/1", probe(lua), "the lazy read did not answer the computed value:\n$lua")
    }

    @Test
    fun `a top-level lazy answers its value, and computes it once`() {
        val lua =
            transpile(
                """
                var evaluations = 0

                fun compute(): Int {
                    evaluations += 1
                    return 9
                }

                val seed: Int by lazy { compute() }

                fun probe(): String = "${'$'}seed/${'$'}seed/${'$'}evaluations"
                """,
            )

        assertEquals("9/9/1", probe(lua), "the top-level lazy read did not answer the computed value:\n$lua")
    }

    @Test
    fun `a multi-statement lazy body assigns its last expression`() {
        val lua =
            transpile(
                """
                var evaluations = 0

                class Holder {
                    val value: Int by lazy {
                        evaluations += 1
                        40 + 2
                    }
                }

                fun probe(): String {
                    val holder = Holder()
                    return "${'$'}{holder.value}/${'$'}{holder.value}/${'$'}evaluations"
                }
                """,
            )

        assertEquals("42/42/1", probe(lua), "the multi-statement lazy body did not answer its last expression:\n$lua")
    }

    @Test
    fun `a lazy body reads the constructor parameters of its own object`() {
        val lua =
            transpile(
                """
                class Holder(val seed: Int) {
                    val scaled: Int by lazy { seed * 10 }
                }

                fun probe(): String = "${'$'}{Holder(4).scaled}"
                """,
            )

        assertEquals("40", probe(lua), "the lazy body did not read its own object's property:\n$lua")
    }

    @Test
    fun `an object's lazy answers its value`() {
        val lua =
            transpile(
                """
                fun compute(): Int = 7

                object Registry {
                    val entries: Int by lazy { compute() }
                }

                fun probe(): String = "${'$'}{Registry.entries}"
                """,
            )

        assertEquals("7", probe(lua), "the object's lazy read did not answer the computed value:\n$lua")
    }
}
