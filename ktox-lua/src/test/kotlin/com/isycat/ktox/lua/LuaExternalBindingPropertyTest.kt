package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * An `externalSource()` getter is a BINDING to a member the target runtime already provides, and a
 * binding never emits a definition.
 *
 * A definition REPLACES the real member. On an emitted class this shipped
 * `function C:GetParent() return externalSource() end` — a method that shadows the engine's own
 * `GetParent` and calls a global that does not exist. 516 such stubs reached pocket2
 * (GetParent/GetCaster/GetCursorTarget/IsFullyCastable) and every unit spawn died at the first read.
 * The function face has held this rule since KTOX-ISSUES #42; the property face now holds it too, in
 * CORE, so no language can drift.
 *
 * The `@NativeName` hooks still run: a binding exists so its USE sites reach the real member, which
 * is what KTOX-ISSUES #27 pins.
 */
class LuaExternalBindingPropertyTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-external-binding-property").toFile()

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
    fun `a bound property on an emitted class emits no definition and still reads the native name`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                class Ability {
                    @get:NativeName("GetParent")
                    val parent: String get() = externalSource()

                    @get:NativeName("GetCaster")
                    val caster: String get() = externalSource()

                    fun describe(): String = this.parent + this.caster
                }
                """,
            )
        assertFalse(
            lua.contains("function Ability:GetParent()"),
            "a binding must not emit a definition — it would shadow the engine's own member:\n$lua",
        )
        assertFalse(
            lua.contains("function Ability:GetCaster()"),
            "a binding must not emit a definition:\n$lua",
        )
        assertFalse(
            lua.contains("externalSource()"),
            "the externalSource marker is not a runtime function — emitting it calls a nil global:\n$lua",
        )
        assertContains(
            lua,
            "self:GetParent()",
            message = "the READ still renames onto the real member — that is what a binding is for:\n$lua",
        )
        assertContains(lua, "self:GetCaster()", message = "…and so does the second one:\n$lua")
    }

    @Test
    fun `an explicit NORMAL behavior still emits the definition`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.TranspileBehavior
                import com.isycat.ktox.annotations.externalSource

                class Ability {
                    @get:NativeName("GetParent", TranspileBehavior.NORMAL)
                    val parent: String get() = "self"
                }
                """,
            )
        assertContains(
            lua,
            "function Ability:GetParent()",
            message = "an explicit NORMAL is the user asking for the definition:\n$lua",
        )
    }
}
