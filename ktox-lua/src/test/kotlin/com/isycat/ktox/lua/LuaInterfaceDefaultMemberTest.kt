package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Emission-shape guards on the default-materializer after its resolution moved into core
 * (`unprovidedInterfaceDefaults`): the lua output the extraction must preserve, and the two
 * deliberate changes that rode along (no Any-member materialization; accessors for a field
 * override of a default-getter property).
 */
class LuaInterfaceDefaultMemberTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-interface-defaults").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun `defaults emit per interface, methods then properties, first interface winning`() {
        val lua =
            transpile(
                """
                interface First {
                    fun act(): String = "f"

                    val tone: String get() = "ft"
                }

                interface Second {
                    fun act(): String = "s"

                    fun also(): String = "sa"

                    val hue: String get() = "sh"
                }

                class Both : First, Second
                """,
            )
        val act = lua.indexOf("function Both:act()")
        val tone = lua.indexOf("function Both:getTone()")
        val also = lua.indexOf("function Both:also()")
        val hue = lua.indexOf("function Both:getHue()")
        assertTrue(act >= 0 && tone >= 0 && also >= 0 && hue >= 0, "all four defaults materialize:\n$lua")
        assertTrue(act < tone && tone < also && also < hue, "per-interface methods-then-properties order:\n$lua")
        // First interface wins the duplicated name: Second's act() must not overwrite it.
        assertContains(lua, "return \"f\"", message = "the FIRST interface's act() wins:\n$lua")
        // Both's act() is First's; Second's own act() stays on Second's table (where `super<Second>.act()` reaches it).
        val bothAct = lua.substring(act).substringBefore("end")
        assertFalse(bothAct.contains("return \"s\""), "the second interface's duplicate act() must not materialize into Both:\n$lua")
    }

    @Test
    fun `a field override of a default-getter property carries the accessor`() {
        val lua =
            transpile(
                """
                interface Tagged {
                    val tag: String get() = "d"
                }

                class Named : Tagged {
                    override val tag: String = "n"
                }
                """,
            )
        assertContains(
            lua,
            "function Named:getTag() return self.tag end",
            message = "a field-backed override of a default-getter property owes the accessor:\n$lua",
        )
        assertFalse(
            lua.contains("function Named:getTag()\n"),
            "the interface default must NOT materialize over the field:\n$lua",
        )
    }

    @Test
    fun `an Any member default never materializes`() {
        // Invalid Kotlin (an interface may not implement an Any member), but PSI accepts it: the
        // materialized default was immediately clobbered by the fqn fallback in lua while JS kept
        // it — the exclusion is what keeps the two backends answering alike.
        val lua =
            transpile(
                """
                interface Described {
                    override fun toString(): String = "iface"
                }

                class C : Described
                """,
            )
        assertFalse(
            lua.contains("return \"iface\""),
            "an Any-member default must not materialize:\n$lua",
        )
        assertContains(lua, "function C:toString()", message = "the fqn fallback still emits:\n$lua")
    }
}
