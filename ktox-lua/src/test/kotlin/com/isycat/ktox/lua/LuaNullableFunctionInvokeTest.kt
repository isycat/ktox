package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `?.invoke` on a nullable function value EXECUTED under LuaJ: as a statement, as the body of a braceless `if`, and as
 * a value. As an `if` body it rendered the value form `f ~= nil and f(a) or nil` where Lua needs a statement, a syntax
 * error that took the whole file down (roshandatingsim's DialogEngine).
 */
class LuaNullableFunctionInvokeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-nullable-invoke").toFile()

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
    fun `a nullable function value invoked safely runs only when it is there`() {
        assertProbe(
            """
            class Dialog {
                var raiseSignal: ((String) -> Unit)? = null
                var onShow: (() -> Unit)? = null
                var log: String = ""

                fun signal(sig: String) {
                    if (sig != "") raiseSignal?.invoke(sig)
                }

                fun either(sig: String) {
                    if (sig == "") onShow?.invoke() else raiseSignal?.invoke(sig)
                }

                fun relay(signals: List<String>) {
                    for (s in signals) raiseSignal?.invoke(s)
                }

                fun pick(n: Int) {
                    when (n) {
                        1 -> onShow?.invoke()
                        else -> raiseSignal?.invoke("n" + n)
                    }
                }

                fun show() {
                    onShow?.invoke()
                }
            }

            fun probe(): String {
                val d = Dialog()
                d.signal("early")
                d.either("")
                d.relay(listOf("x"))
                d.pick(1)
                d.show()
                d.raiseSignal = { d.log += "[" + it + "]" }
                d.onShow = { d.log += "shown" }
                d.signal("go")
                d.signal("")
                d.either("")
                d.either("e")
                d.relay(listOf("r1", "r2"))
                d.pick(1)
                d.pick(2)
                d.show()
                val add: ((Int, Int) -> Int)? = { a, b -> a + b }
                val none: ((Int, Int) -> Int)? = null
                return d.log + "|" + (add?.invoke(2, 3) ?: -1) + "|" + (none?.invoke(2, 3) ?: -1)
            }
            """,
            "[go]shown[e][r1][r2]shown[n2]shown|5|-1",
        )
    }
}
