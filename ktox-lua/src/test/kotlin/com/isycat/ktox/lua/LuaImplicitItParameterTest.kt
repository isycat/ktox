package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A lambda with an implicit `it`, passed to a program function whose parameter is a function type,
 * EXECUTED under LuaJ — the twin of CppImplicitItParameterTest, where the call did not compile.
 */
class LuaImplicitItParameterTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-implicit-it").toFile()

    @Test
    fun `an implicit it lambda is accepted by a function-typed parameter`() {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file =
                    File(tempDir, "Test.kt").apply {
                        writeText(
                            """
                            fun twice(block: (Int) -> Int): Int = block(1) + block(2)

                            inline fun each(xs: List<Int>, block: (Int) -> Unit) {
                                for (x in xs) block(x)
                            }

                            fun probe(): String {
                                var seen = 0
                                each(listOf(4, 5)) { seen += it }
                                val doubled = twice { it * 10 }
                                return "${'$'}seen|${'$'}doubled"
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
        assertEquals("9|30", actual, "probe() under LuaJ:\n$lua")
    }
}
