package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * A property-level `@NativeName` on a property that HAS an accessor names that accessor.
 *
 * It was read as a FIELD rename instead. There is no field here — the value only exists once the
 * accessor runs — so the rename was dropped and the generated `getAlive()` shipped next to a
 * binding that plainly said `IsAlive`, a method name no engine handle has. The definition emitters
 * had always named the accessor from this annotation; only the READ drifted, and the two spellings
 * of the same intent stopped agreeing: `@get:NativeName` worked, the bare form did not.
 *
 * A property with no accessor keeps the field rename it always had — there the annotation really
 * does name a key.
 */
class LuaPropertyNativeNameTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-property-native-name").toFile()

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
    fun `a property-level NativeName names the accessor it annotates`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                @NativeName("CHandle")
                interface Handle {
                    @NativeName("IsAlive")
                    val alive: Boolean get() = externalSource()

                    @get:NativeName("IsAwake")
                    val awake: Boolean get() = externalSource()
                }

                object R {
                    fun a(h: Handle): Boolean = h.alive

                    fun b(h: Handle): Boolean = h.awake
                }
                """,
            )
        assertContains(lua, "h:IsAlive()", message = "a property-level NativeName names the accessor:\n$lua")
        assertFalse(lua.contains("h:getAlive()"), "the generated name reaches nothing on a handle:\n$lua")
        assertFalse(lua.contains("h.IsAlive"), "there is no field here — the accessor is the value:\n$lua")
        // The @get: spelling is the one that always worked; it must keep working.
        assertContains(lua, "h:IsAwake()", message = "the @get: spelling is unchanged:\n$lua")
    }

    @Test
    fun `a property-level NativeName on a plain property is still a field rename`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName

                class Score {
                    @NativeName("streak_count")
                    var streak: Int = 0

                    fun bump() {
                        this.streak = this.streak + 1
                    }
                }
                """,
            )
        assertContains(
            lua,
            "self.streak_count",
            message = "a property with no accessor is a FIELD, and the annotation names the key:\n$lua",
        )
        assertFalse(lua.contains("self:getStreak_count()"), "a plain field is not an accessor call:\n$lua")
    }
}
