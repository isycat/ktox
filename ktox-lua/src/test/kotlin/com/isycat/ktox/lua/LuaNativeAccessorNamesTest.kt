package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import org.luaj.vm2.lib.jse.JsePlatform

/**
 * A SOURCE class whose accessors carry @get:/@set:NativeName, EXECUTED under LuaJ: the property keeps its backing
 * field and the class defines `GetHp`/`SetHp`/`GetName` under the annotated names, which every use site and any
 * hand-written lua calls. Lua had this; the JS and C++ twins are the ones that lacked it.
 */
class LuaNativeAccessorNamesTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-native-accessors").toFile()

    private fun probe(source: String): String =
        runCatching {
            val transpiler = KotlinToLuaTranspiler()
            val lua =
                try {
                    val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                    transpiler.transpile(file, allSourceFiles = listOf(file))
                } finally {
                    transpiler.close()
                }
            val globals = JsePlatform.standardGlobals()
            globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
            runCatching {
                val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                globals.load(chunk, "Test.lua").call()
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message}\n$lua" }
        }.getOrElse { "!! transpile: ${it.message?.take(400)}" }

    @Test
    fun `annotated accessors execute`() {
        assertEquals(
            "30|hero|y!",
            probe(
                """
                import com.isycat.ktox.annotations.NativeName

                class Hero {
                    @get:NativeName("GetHp")
                    @set:NativeName("SetHp")
                    var hp: Int = 10

                    @get:NativeName("GetName")
                    val name: String
                        get() = "hero"

                    @get:NativeName("GetLabel")
                    @set:NativeName("SetLabel")
                    var label: String = "x"
                        set(value) {
                            field = value + "!"
                        }
                }

                fun probe(): String {
                    val h = Hero()
                    h.hp += 5
                    h.hp = h.hp * 2
                    h.label = "y"
                    return "" + h.hp + "|" + h.name + "|" + h.label
                }
                """,
            ),
        )
    }

    @Test
    fun `annotated accessors are defined under their names`() {
        val file = File(tempDir, "Names.kt").apply { writeText("""
                import com.isycat.ktox.annotations.NativeName

                class Hero {
                    @get:NativeName("GetHp")
                    @set:NativeName("SetHp")
                    var hp: Int = 10

                    @get:NativeName("GetName")
                    val name: String
                        get() = "hero"

                    @get:NativeName("GetLabel")
                    @set:NativeName("SetLabel")
                    var label: String = "x"
                        set(value) {
                            field = value + "!"
                        }
                }

                fun probe(): String {
                    val h = Hero()
                    h.hp += 5
                    h.hp = h.hp * 2
                    h.label = "y"
                    return "" + h.hp + "|" + h.name + "|" + h.label
                }
""".trimIndent()) }
        val transpiler = KotlinToLuaTranspiler()
        val out = try { transpiler.transpile(file, allSourceFiles = listOf(file)) } finally { transpiler.close() }
        kotlin.test.assertTrue(out.contains("function Hero:GetHp()") && out.contains("function Hero:SetHp(value)") && out.contains("function Hero:GetName()") && out.contains("function Hero:SetLabel(value)"), "the class must define the annotated accessors:" + System.lineSeparator() + out)
    }

    @Test
    fun `an object's annotated accessors execute`() {
        assertEquals(
            "30|hero|y!",
            probe(
                """
                import com.isycat.ktox.annotations.NativeName

                object Config {
                    @get:NativeName("GetHp")
                    @set:NativeName("SetHp")
                    var hp: Int = 10

                    @get:NativeName("GetName")
                    val name: String
                        get() = "hero"

                    @get:NativeName("GetLabel")
                    @set:NativeName("SetLabel")
                    var label: String = "x"
                        set(value) {
                            field = value + "!"
                        }
                }

                fun probe(): String {
                    Config.hp += 5
                    Config.hp = Config.hp * 2
                    Config.label = "y"
                    return "" + Config.hp + "|" + Config.name + "|" + Config.label
                }
                """,
            ),
        )
    }
}
