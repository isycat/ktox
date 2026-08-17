package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A top-level accessor-bodied property emits the getter/setter FUNCTION pair core routes its
 * reads and writes to.
 *
 * EXECUTED, because the wrong output looked clean: the property fell through to `name = nil`
 * while every read emitted `getName()` — an undefined global called, a hard lua error the first
 * time anything touched the value.
 */
class LuaTopLevelAccessorPropertyTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-top-accessor").toFile()

    private fun probe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a top-level getter-bodied val reads through its accessor`() {
        assertEquals(
            "6/7",
            probe(
                """
                var backing = 5

                val top: Int
                    get() = backing + 1

                fun probe(): String {
                    val a = top
                    backing = 6
                    return "${'$'}a/${'$'}top"
                }
                """,
            ),
        )
    }

    @Test
    fun `a top-level var with accessor bodies writes through its setter`() {
        assertEquals(
            "10/wrote:3",
            probe(
                """
                var store = "10"

                var top: String
                    get() = store
                    set(value) {
                        store = "wrote:" + value
                    }

                fun probe(): String {
                    val before = top
                    top = "3"
                    return before + "/" + top
                }
                """,
            ),
        )
    }
}
