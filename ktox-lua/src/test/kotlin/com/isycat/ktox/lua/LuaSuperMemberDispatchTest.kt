package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * `super.member(...)` reaches the BASE implementation, EXECUTED under LuaJ.
 *
 * A class is a table whose `__index` points at its base, so the `:` sugar would find the override
 * again and recurse until the stack died — which is why these run rather than assert on emission:
 * the wrong answer here is not a wrong string, it is an infinite loop.
 */
class LuaSuperMemberDispatchTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-super-member").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun run(
        source: String,
        expression: String,
    ): String {
        val lua = transpile(source)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        assertFalse(lua.contains("self:onCreated()"), "a super call must not dispatch through self:\n$lua")
        return runCatching { globals.load("return tostring($expression)", "case.lua").call().tojstring() }
            .getOrElse { "!! ${it.message}" }
    }

    @Test
    fun `super call runs the base body and then the override's own`() {
        val answer =
            run(
                """
                open class Base {
                    var log: String = ""
                    open fun onCreated() { log += "base " }
                }

                class Sub : Base() {
                    override fun onCreated() {
                        super.onCreated()
                        log += "sub"
                    }
                }

                fun probe(): String {
                    val s = Sub()
                    s.onCreated()
                    return s.log
                }
                """,
                "probe()",
            )
        assertEquals("base sub", answer)
    }

    @Test
    fun `super call passes its arguments through in order`() {
        val answer =
            run(
                """
                open class Base {
                    open fun describe(name: String, level: Int): String = "${'$'}name/${'$'}level"
                }

                class Sub : Base() {
                    override fun describe(name: String, level: Int): String = "sub:" + super.describe(name, level + 1)
                }

                fun probe(): String = Sub().describe("axe", 4)
                """,
                "probe()",
            )
        assertEquals("sub:axe/5", answer)
    }

    @Test
    fun `super call reaches a grandparent implementation through the middle class`() {
        val answer =
            run(
                """
                open class Root {
                    open fun tag(): String = "root"
                }

                open class Middle : Root() {
                    override fun tag(): String = "middle(" + super.tag() + ")"
                }

                class Leaf : Middle() {
                    override fun tag(): String = "leaf(" + super.tag() + ")"
                }

                fun probe(): String = Leaf().tag()
                """,
                "probe()",
            )
        assertEquals("leaf(middle(root))", answer)
    }

    @Test
    fun `an interface default body is reached through its own name`() {
        val lua =
            transpile(
                """
                interface Named {
                    fun label(): String = "named"
                }

                class Unit : Named {
                    override fun label(): String = super.label() + "!"
                }
                """,
            )
        assertContains(lua, "Named.label(self)")
    }

    @Test
    fun `an explicit super qualifier names the type it asks for`() {
        val lua =
            transpile(
                """
                interface Named {
                    fun label(): String = "named"
                }

                open class Base {
                    open fun label(): String = "base"
                }

                class Unit : Base(), Named {
                    override fun label(): String = super<Named>.label()
                }
                """,
            )
        assertContains(lua, "Named.label(self)")
        assertFalse(lua.contains("Base.label(self)"), "the qualifier was ignored:\n$lua")
    }

    @Test
    fun `an unqualified super with an interface beside the base means the BASE`() {
        val lua =
            transpile(
                """
                interface Marker

                open class Base {
                    open fun label(): String = "base"
                }

                class Unit : Marker, Base() {
                    override fun label(): String = super.label() + "!"
                }
                """,
            )
        assertContains(lua, "Base.label(self)")
        assertFalse(lua.contains("Marker.label(self)"), "an interface was mistaken for the base:\n$lua")
    }

    /** The shape every pocket2 ability has: a classpath hook the engine calls by its native name. */
    @Test
    fun `a super call to a @NativeName hook uses the NATIVE name the override was emitted under`() {
        val lua =
            transpile(
                """
                open class Base : AbilityFixture {
                    override fun getSpecialValueFor(name: String): Float = 1f
                }

                class Sub : Base() {
                    override fun getSpecialValueFor(name: String): Float = super.getSpecialValueFor(name) + 1f
                }
                """,
            )
        assertContains(lua, "function Base:GetSpecialValueFor(name)")
        assertContains(lua, "Base.GetSpecialValueFor(self, name)")
        assertFalse(lua.contains("getSpecialValueFor"), "the Kotlin name reached the output:\n$lua")
    }

    @Test
    fun `a base PROPERTY read through super is rejected, not answered with a wrong storage`() {
        val failure =
            assertFailsWith<Exception> {
                transpile(
                    """
                    open class Base {
                        open val label: String = "base"
                    }

                    class Sub : Base() {
                        override val label: String get() = super.label + "!"
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "super.label")
    }
}
