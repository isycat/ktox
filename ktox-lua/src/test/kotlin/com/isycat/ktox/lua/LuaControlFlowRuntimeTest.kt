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

    @Test
    fun `labelled break and continue leave the loop they name`() {
        // A labelled loop did not render at all, and a labelled jump rendered as the plain one, out
        // of the innermost loop. The last pair repeats its label: the inner loop is the one named.
        assertProbe(
            """
            fun probe(): String {
                var a = 0
                outer@ for (x in listOf(1, 2, 3)) {
                    for (y in listOf(1, 2, 3)) {
                        if (y == 2) continue@outer
                        if (x == 3) break@outer
                        a += 1
                    }
                    a += 100
                }
                var b = 0
                rows@ while (b < 10) {
                    var i = 0
                    while (true) {
                        i++
                        if (i > 3) break@rows
                        b += 4
                    }
                }
                var c = 0
                var k = 0
                spin@ do {
                    k++
                    for (j in 0 until 5) {
                        if (j == 1) continue@spin
                        c += 10
                    }
                    c += 1000
                } while (k < 3)
                var d = 0
                same@ for (p in listOf(1, 2)) {
                    same@ for (q in listOf(10, 20)) {
                        if (q == 20) continue@same
                        d += p * q
                    }
                    d += 1000
                }
                return "${'$'}a:${'$'}b:${'$'}c:${'$'}d"
            }
            """,
            "2:12:30:2030",
        )
    }
}
