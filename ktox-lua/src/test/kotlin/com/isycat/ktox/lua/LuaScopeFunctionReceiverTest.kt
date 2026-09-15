package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A scope function's receiver EXECUTED under LuaJ: `apply` and `also` hand their lambda the receiver they were called
 * on, however that receiver is spelled. The JS twin shadowed a receiver named like the lambda's parameter.
 */
class LuaScopeFunctionReceiverTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-scope-receiver").toFile()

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
    fun `apply and also on a receiver spelled like their parameter answer that receiver`() {
        assertProbe(
            """
            class Step {
                var sound: String = ""
            }

            infix fun Step.sound(handle: String): Step = apply { sound = handle }

            fun Step.loud(): Step = also { it.sound = it.sound + "!" }

            fun probe(): String {
                val a = (Step() sound "boom").loud().sound
                val b = listOf(Step()).map { it.also { it.sound = "y" } }.first().sound
                return "${'$'}a|${'$'}b"
            }
            """,
            "boom!|y",
        )
    }
}
