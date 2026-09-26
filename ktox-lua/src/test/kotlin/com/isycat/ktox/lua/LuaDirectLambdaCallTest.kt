package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * A lambda called where it is written, EXECUTED under LuaJ: `{ x: Int -> x + 1 }(3)` and `C::f.invoke(c, 3)` (the
 * reference becomes a lambda) were written `function(x) ... end(3)`, a syntax error - lua calls a function literal
 * only in parentheses. Core parenthesizes the bare form once for every target; the parenthesized spellings, a
 * bound reference and a held reference already ran. Every expected value is what the same Kotlin answers here.
 */
class LuaDirectLambdaCallTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-direct-lambda-call").toFile()

    private fun probe(source: String): String =
        runCatching {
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
            runCatching {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, "Test.lua").call()
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message}\n$lua" }
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    private class C(val base: Int = 10) {
        fun f(n: Int): Int = base + n
    }

    private fun expected(): String {
        val direct = { x: Int -> x + 1 }(3)
        val wrapped = ({ x: Int -> x * 2 })(4)
        val unbound = (C::f)(C(), 3)
        val invoked = C::f.invoke(C(20), 4)
        val c = C(30)
        val bound = (c::f)(5)
        val held: (C, Int) -> Int = C::f
        val viaHeld = held(C(40), 6)
        return "$direct|$wrapped|$unbound|$invoked|$bound|$viaHeld"
    }

    @Test
    fun `a lambda and a reference called where they are written`() {
        assertEquals(
            expected(),
            probe(
                """
                class C(val base: Int = 10) {
                    fun f(n: Int): Int = base + n
                }

                fun probe(): String {
                    val direct = { x: Int -> x + 1 }(3)
                    val wrapped = ({ x: Int -> x * 2 })(4)
                    val unbound = (C::f)(C(), 3)
                    val invoked = C::f.invoke(C(20), 4)
                    val c = C(30)
                    val bound = (c::f)(5)
                    val held: (C, Int) -> Int = C::f
                    val viaHeld = held(C(40), 6)
                    return "${'$'}{direct}|${'$'}{wrapped}|${'$'}{unbound}|${'$'}{invoked}|${'$'}{bound}|${'$'}{viaHeld}"
                }
                """,
            ),
        )
    }
}
