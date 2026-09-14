package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Control flow EXECUTED under LuaJ: where a `try`, a loop or a jump hands control is only visible by
 * running it. Each probe's `probe()` answers a string built along the path the program took; a file
 * that fails to load answers `!!` and the loader's message.
 */
class LuaControlFlowRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-control-flow").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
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
    }

    @Test
    fun `a try with only a finally runs the finally on every exit`() {
        assertProbe(
            """
            var trail = ""

            fun work(fail: Boolean): Int {
                try {
                    trail += "body;"
                    if (fail) return 1
                    trail += "after;"
                } finally {
                    trail += "finally;"
                }
                return 2
            }

            fun risky(fail: Boolean): String {
                var out = "start"
                try {
                    try {
                        if (fail) throw IllegalStateException("boom")
                        out += ":ok"
                    } finally {
                        out += ":cleanup"
                    }
                } catch (e: IllegalStateException) {
                    out += ":caught"
                }
                return out
            }

            fun probe(): String {
                val a = work(false)
                val b = work(true)
                return "${'$'}a,${'$'}b,${'$'}trail|" + risky(false) + "|" + risky(true)
            }
            """,
            "2,1,body;after;finally;body;finally;|start:ok:cleanup|start:cleanup:caught",
        )
    }
}
