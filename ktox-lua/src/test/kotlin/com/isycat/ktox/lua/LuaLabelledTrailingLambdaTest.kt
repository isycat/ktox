package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A LABELLED trailing lambda (`calls tag@{ … }`) is one argument, EXECUTED under LuaJ.
 *
 * The argument list dropped a trailing lambda only when its expression was the lambda itself; a
 * labelled one's expression is the label, so it was passed twice — once in the slot before it, where
 * `calls(extra, block)` bound the function to `extra`.
 */
class LuaLabelledTrailingLambdaTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-labelled-lambda").toFile()

    @Test
    fun `a labelled trailing lambda is passed once`() {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            fun calls(extra: String = "none", block: () -> Int): String = "${'$'}extra:${'$'}{block()}"

                            fun probe(): String {
                                val plain = calls { 1 }
                                val labelled = calls tag@{ return@tag 2 }
                                return "${'$'}plain|${'$'}labelled"
                            }
                            """.trimIndent(),
                        )
                    }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val lib = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(lib.readText(), name).call()
        }
        globals.load("require = function() end", "stub.lua").call()
        globals.load(lua, "Test.lua").call()
        val actual = globals.load("return tostring(probe())", "probe.lua").call().tojstring()
        assertEquals("none:1|none:2", actual, "probe() under LuaJ:\n$lua")
    }
}
