package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A statement `x?.let { … }` whose lambda answers nothing, EXECUTED under LuaJ — the twin of
 * CppSafeLetStatementTest, where no such statement compiled.
 */
class LuaSafeLetStatementTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-safe-let").toFile()

    @Test
    fun `a safe let whose lambda answers nothing runs only for a value`() {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            var seen = 0

                            fun touch(v: Int?) {
                                v?.let { seen += it }
                            }

                            fun probe(): String {
                                touch(3)
                                touch(null)
                                touch(4)
                                return "${'$'}seen"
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
        assertEquals("7", actual, "probe() under LuaJ:\n$lua")
    }
}
