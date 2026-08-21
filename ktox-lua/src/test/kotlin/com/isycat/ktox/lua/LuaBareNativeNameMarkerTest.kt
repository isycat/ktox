package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * `@NativeName` is the binding MARKER first and a rename second, so it takes no argument when the
 * native name is already the declaration's own.
 *
 * There is no other way to say "this exists in the target runtime" — a bare `interface PocketUnit`
 * is an ordinary ktox interface with emitted implementors — so the annotation stays required. What
 * was required for no reason is the ARGUMENT: `@NativeName("PocketUnit") interface PocketUnit`
 * repeats the declaration back at itself, and a rename that renames nothing is a spelling waiting to
 * drift out of sync with the name beside it.
 */
class LuaBareNativeNameMarkerTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-bare-native-name").toFile()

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
    fun `a bare NativeName marks an interface extern under its own name`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                @NativeName
                interface PocketUnit {
                    @get:NativeName("GetUnitName")
                    val unitName: String get() = externalSource()

                    val label: String get() = "unit " + this.unitName
                }

                object Probe {
                    fun labelOf(u: PocketUnit): String = u.label
                }
                """,
            )
        assertFalse(lua.contains("PocketUnit = {}"), "the marker suppresses the definition:\n$lua")
        assertContains(
            lua,
            "function PocketUnit_getLabel(self)",
            message = "the extern free face keys on the declaration's own name:\n$lua",
        )
        assertContains(lua, "PocketUnit_getLabel(u)", message = "and the call site agrees:\n$lua")
        assertContains(lua, "self:GetUnitName()", message = "the renamed accessor still renames:\n$lua")
    }

    @Test
    fun `a bare NativeName on a function keeps the source name and emits no definition`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                @NativeName
                fun Msg(text: String): Unit = externalSource()

                fun shout() = Msg("hi")
                """,
            )
        assertFalse(lua.contains("function Msg("), "a binding emits no definition:\n$lua")
        assertContains(lua, "Msg(\"hi\")", message = "the call site keeps the declaration's own name:\n$lua")
    }
}
