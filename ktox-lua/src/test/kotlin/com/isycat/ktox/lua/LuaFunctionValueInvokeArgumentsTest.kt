package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Calls through a function value EXECUTED under LuaJ, with a program class's `operator fun invoke` in the same source
 * set. A function type's `invoke` has no declaration, so its parameters were looked up by name and that class's were
 * found: each defaulted parameter padded the call with a nil (`cb(sig, nil, nil, nil)`, roshandatingsim's
 * DialogEngine), and a trailing lambda went in after them.
 */
class LuaFunctionValueInvokeArgumentsTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-function-value-arguments").toFile()

    /** Runs `probe()` under LuaJ, asserts it answered [expected], and returns the emitted Lua. */
    private fun assertProbe(
        source: String,
        expected: String,
    ): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val lib = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(lib.readText(), name).call()
        }
        // The emitted file opens with `require("ktox-lib")`; the lib is already in these globals.
        globals.load("require = function() end", "stub.lua").call()
        val actual =
            runCatching {
                globals.load(lua, "Test.lua").call()
                globals.load("return tostring(probe())", "probe.lua").call().tojstring()
            }.getOrElse { "!! ${it.message}" }
        assertEquals(expected, actual, "probe() under LuaJ:\n$lua")
        return lua
    }

    @Test
    fun `a call through a function value passes exactly its own arguments`() {
        val lua =
            assertProbe(
                """
                class Speaker {
                    operator fun invoke(text: String, a: Int = 0, b: Int = 0, c: Int = 0): String = text + (a + b + c)
                }

                fun probe(): String {
                    val add: ((Int, Int) -> Int)? = { a, b -> a + b }
                    val twice: (Int, () -> Int) -> Int = { a, f -> a + f() + f() }
                    val maybeTwice: ((Int, () -> Int) -> Int)? = twice
                    return listOf(
                        add?.invoke(2, 3),
                        twice.invoke(1) { 2 },
                        maybeTwice?.invoke(1) { 3 },
                        Speaker()("hi", 1),
                        Speaker().invoke("yo"),
                    ).joinToString("|")
                }
                """,
                "5|5|7|hi1|yo0",
            )
        assertFalse(Regex("""\((?:2, 3|1)(?:, nil)+""").containsMatchIn(lua), "a function value's call is padded:\n$lua")
    }
}
