package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

class ZzCompanionLazyProbeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-companion-lazy").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun run(lua: String): String =
        runCatching {
            val globals = JsePlatform.standardGlobals()
            globals.load(lua, "@Test.lua").call()
            "RESULT:" + globals.get("probe").call().tojstring()
        }.getOrElse { "THREW:$it" }

    @Test
    fun `companion lazy`() {
        val lua =
            transpile(
                """
                class H {
                    companion object {
                        val entries: Int by lazy { 7 }
                    }
                }

                fun probe(): String = "${'$'}{H.entries}"
                """,
            )
        File("D:/w/ktox/zz-companion-lazy-lua.txt").writeText(
            "--- EMITTED ---\n" + lua + "\n--- LUAJ ---\n" + run(lua) + "\n",
        )
    }
}
