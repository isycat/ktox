package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `by lazy` computes once, whatever the value turns out to be.
 *
 * EXECUTED and COUNTING, because the wrong answer looks right: the memo was "have I got a value
 * yet" spelled as "is the slot still nil", so a lazy answering null or false recomputed on every
 * read — the value was still correct, and every side effect in the body happened again.
 */
class LuaLazyCachingTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-lazy-caching").toFile()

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
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a lazy null computes once`() {
        assertEquals(
            "null/null/1",
            probe(
                """
                var runs = 0

                val cached: String? by lazy {
                    runs += 1
                    null
                }

                fun probe(): String {
                    val a = cached
                    val b = cached
                    return "${'$'}a/${'$'}b/${'$'}runs"
                }
                """,
            ),
        )
    }

    @Test
    fun `a lazy false computes once`() {
        assertEquals(
            "false/false/1",
            probe(
                """
                var runs = 0

                val cached: Boolean by lazy {
                    runs += 1
                    false
                }

                fun probe(): String {
                    val a = cached
                    val b = cached
                    return "${'$'}a/${'$'}b/${'$'}runs"
                }
                """,
            ),
        )
    }

    @Test
    fun `a member lazy null computes once`() {
        assertEquals(
            "null/null/1",
            probe(
                """
                var runs = 0

                class Holder {
                    val cached: String? by lazy {
                        runs += 1
                        null
                    }
                }

                fun probe(): String {
                    val h = Holder()
                    val a = h.cached
                    val b = h.cached
                    return "${'$'}a/${'$'}b/${'$'}runs"
                }
                """,
            ),
        )
    }

    @Test
    fun `a lazy with a real value still caches`() {
        assertEquals(
            "7/7/1",
            probe(
                """
                var runs = 0

                val cached: Int by lazy {
                    runs += 1
                    7
                }

                fun probe(): String = "${'$'}cached/${'$'}cached/${'$'}runs"
                """,
            ),
        )
    }

    @Test
    fun `two instances each compute their own`() {
        assertEquals(
            "1/2/2",
            probe(
                """
                var runs = 0

                class Holder(val n: Int) {
                    val cached: Int by lazy {
                        runs += 1
                        n
                    }
                }

                fun probe(): String = "${'$'}{Holder(1).cached}/${'$'}{Holder(2).cached}/${'$'}runs"
                """,
            ),
        )
    }
}
