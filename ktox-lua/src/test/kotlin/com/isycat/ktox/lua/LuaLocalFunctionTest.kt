package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * A LOCAL function declares `local function name(...)` in the body it sits in, and its name is
 * that statement's own identifier: Lua's grammar spells it only for a non-keyword, and a local has
 * no bracket form the way a member does. A local named with a reserved word is refused, loudly —
 * emitted, it was a load-time syntax error the whole file died of.
 */
class LuaLocalFunctionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-local-function").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun run(lua: String): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load("require = function() end", "stub.lua").call()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a local function named with a Lua reserved word is refused`() {
        val thrown =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    fun probe(): String {
                        fun local(): String = "x"
                        return local()
                    }
                    """,
                )
            }
        assertContains(thrown.message.orEmpty(), "local function 'local'")
        assertContains(thrown.message.orEmpty(), "reserved word")
    }

    /** The plain shape keeps its `local function`, in the scope it is written in. */
    @Test
    fun `a local function declares local in the body it sits in`() {
        val lua =
            transpile(
                """
                class Counter(val base: Int) {
                    fun total(): Int {
                        fun twice(n: Int): Int = n * 2
                        return twice(base) + twice(1)
                    }
                }

                fun probe(): String = "" + Counter(4).total()
                """,
            )
        assertEquals("10", run(lua), lua)
        assertContains(lua, "    local function twice(n)", message = lua)
    }
}
