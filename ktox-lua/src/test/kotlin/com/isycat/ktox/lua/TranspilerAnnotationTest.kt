package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerAnnotationTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    private fun transpileSource(source: String, rootNamespace: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, rootNamespace = rootNamespace, allSourceFiles = listOf(file))
    }

    @Test
    fun `ReplaceReferencesWithLiteral property is not emitted as Lua declaration`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            """.trimIndent()
        )
        assertFalse(lua.contains("DEMO_STOP ="), "Replaced property should not be emitted")
    }

    @Test
    fun `ReplaceReferencesWithLiteral replaces references in function body`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            fun registerEvent() {
                listenForEvent(DEMO_STOP)
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function registerEvent()
                listenForEvent("demo_stop")
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `ReplaceReferencesWithLiteral replaces references in return statement`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            fun getKey(): String = DEMO_STOP
            """.trimIndent()
        )
        assertContains(
            lua, """
            function getKey()
                return "demo_stop"
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `ReplaceReferencesWithLiteral replaces references in class method`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            class EventBus {
                fun listen() {
                    subscribe(DEMO_STOP)
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function EventBus:listen()
                subscribe("demo_stop")
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `multiple ReplaceReferencesWithLiteral properties all inline correctly`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            @ReplaceReferencesWithLiteral("npc_spawned")
            val NPC_SPAWNED: String = ""
            fun handle() {
                on(DEMO_STOP)
                on(NPC_SPAWNED)
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function handle()
                on("demo_stop")
                on("npc_spawned")
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `NativeName on class renames it in Lua`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.TranspileBehavior
            @NativeName("PoTayToeHaver", TranspileBehavior.NORMAL)
            class PotatoHaver {
                var potato: String = "potato"
            }
            """.trimIndent()
        )
        assertContains(lua, "PoTayToeHaver = {}")
        assertFalse(lua.contains("PotatoHaver = {}"), "Original class name should not appear as table")
    }

    @Test
    fun `get NativeName on property emits getter method via core`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            class Entity {
                @get:NativeName("GetHealth")
                var health: Int = 100
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function Entity:GetHealth()
                return self.health
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `set NativeName on property emits setter method via core`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            class Entity {
                @set:NativeName("SetHealth")
                var health: Int = 100
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function Entity:SetHealth(value)
                self.health = value
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `increment-decrement on a getter-setter property routes through the setter`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName
                class Entity {
                    @get:NativeName("GetHealth")
                    @set:NativeName("SetHealth")
                    var health: Int = 100
                }
                fun bump(e: Entity) {
                    e.health++
                    e.health--
                }
                """.trimIndent(),
            )
        // Must use the setter; `e:GetHealth() = e:GetHealth() + 1` is invalid Lua (assign to a call).
        assertContains(lua, "e:SetHealth(ktox_wrap32(e:GetHealth() + 1))")
        assertContains(lua, "e:SetHealth(ktox_wrap32(e:GetHealth() - 1))")
        assertFalse(lua.contains("e:GetHealth() ="), "must not assign to the getter call:\n$lua")
    }

    @Test
    fun `get and set NativeName emit both getter and setter methods via core`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            class Entity {
                @get:NativeName("GetHealth")
                @set:NativeName("SetHealth")
                var health: Int = 100
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function Entity:GetHealth()
                return self.health
            end
            """.trimIndent().trim()
        )
        assertContains(
            lua, """
            function Entity:SetHealth(value)
                self.health = value
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `CallConstructorClass annotation changes constructor call to ClassName()`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.lua.CallConstructorClass
            @CallConstructorClass
            class Vector(val x: Double, val y: Double)

            fun test() {
                val v = Vector(1.0, 2.0)
            }
            """.trimIndent()
        )
        assertContains(lua, "local v = Vector(1.0, 2.0)")
        assertFalse(lua.contains("Vector:new(1.0, 2.0)"))
        // Class declaration emits a __call metamethod so ClassName(args) works at runtime.
        assertContains(lua, "setmetatable(Vector, {__call = function(cls, ...) return cls:new(...) end})")
    }

    @Test
    fun `CallConstructorClass on classpath dependency class applies across project boundaries`() {
        // lua.CallConstructorLibClass is a compiled class on the test classpath (not a source file).
        // This test verifies that @CallConstructorClass annotations on dependency classes are
        // resolved via classpath reflection rather than PSI, matching real Gradle dependency usage.
        val lua = transpileSource(
            """
            import lua.CallConstructorLibClass

            fun test() {
                val x = CallConstructorLibClass(42)
            }
            """.trimIndent()
        )
        assertContains(lua, "local x = CallConstructorLibClass(42)")
        assertFalse(lua.contains("CallConstructorLibClass:new(42)"))
    }

    @Test
    fun `AltConstructor annotation changes constructor call to ClassName()`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.AltConstructor
            @AltConstructor
            class Vector(val x: Double, val y: Double)

            fun test() {
                val v = Vector(1.0, 2.0)
            }
            """.trimIndent()
        )
        assertContains(lua, "local v = Vector(1.0, 2.0)")
        assertFalse(lua.contains("Vector:new(1.0, 2.0)"))
        // Class declaration emits a __call metamethod so ClassName(args) works at runtime.
        assertContains(lua, "setmetatable(Vector, {__call = function(cls, ...) return cls:new(...) end})")
    }

    @Test
    fun `AltConstructor on classpath dependency class applies across project boundaries`() {
        // lua.AltConstructorLibClass is a compiled class on the test classpath (not a source file),
        // annotated with @AltConstructor from ktox-annotations (no ktox-lua dependency).
        // This test verifies that @AltConstructor annotations on dependency classes are resolved
        // via classpath reflection and trigger the same transpiler as @CallConstructorClass.
        val lua = transpileSource(
            """
            import lua.AltConstructorLibClass

            fun test() {
                val x = AltConstructorLibClass(42)
            }
            """.trimIndent()
        )
        assertContains(lua, "local x = AltConstructorLibClass(42)")
        assertFalse(lua.contains("AltConstructorLibClass:new(42)"))
    }


    @Test
    fun `ReplaceReferencesWithLiteral on classpath dependency property inlines literal`() {
        // game.PLAYER_CHAT is a compiled property on the test classpath (not a source file),
        // annotated with @ReplaceReferencesWithLiteral("player_chat").
        // This test verifies that the annotation is resolved via classpath reflection and the
        // literal is inlined at every reference site — the same behaviour as for source-defined
        // @ReplaceReferencesWithLiteral properties.
        val lua = transpileSource(
            """
            import game.PLAYER_CHAT

            fun registerEvent() {
                listenForEvent(PLAYER_CHAT)
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function registerEvent()
                listenForEvent("player_chat")
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `ReplaceReferencesWithLiteral on classpath dependency property not emitted as Lua identifier`() {
        // When a symbol from the classpath has @ReplaceReferencesWithLiteral, references to it
        // in Lua statements must use the inlined literal, never the bare Kotlin identifier.
        val lua = transpileSource(
            """
            import game.PLAYER_CHAT

            fun registerEvent() {
                listenForEvent(PLAYER_CHAT)
            }
            """.trimIndent()
        )
        // The identifier must not appear unquoted in any Lua expression context.
        // We exclude occurrences immediately preceded by a quote or slash (as in
        // ktox_require("game/PLAYER_CHAT")), which are string-literal paths, not identifiers.
        val bareIdentifierPattern = Regex("""(?<!["/])PLAYER_CHAT""")
        assertFalse(
            bareIdentifierPattern.containsMatchIn(lua),
            "Classpath-replaced symbol must not appear as a bare Lua identifier, got:\n$lua",
        )
    }

    @Test
    fun `get and set NativeName on constructor param uses getter and setter calls in Lua`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            open class Panel(
                @get:NativeName("BAcceptsFocus")
                @set:NativeName("SetAcceptsFocus")
                open var acceptsfocus: Boolean? = null,
            )

            class GoodDayHud : Panel() {
                fun onLoad() {
                    acceptsfocus = true
                    val focusval = acceptsfocus
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function GoodDayHud:onLoad()
                self:SetAcceptsFocus(true)
                local focusval = self:BAcceptsFocus()
            end
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `get and set NativeName on body property uses getter and setter calls in Lua`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            class Entity {
                @get:NativeName("GetHealth")
                @set:NativeName("SetHealth")
                var health: Int = 100

                fun useHealth() {
                    health = 200
                    val h = health
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function Entity:useHealth()
                self:SetHealth(200)
                local h = self:GetHealth()
            end
            """.trimIndent().trim(),
        )
    }
}
