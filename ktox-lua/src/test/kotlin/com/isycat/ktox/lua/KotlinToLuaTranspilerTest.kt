package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
/**
 * Tests for the Kotlin-to-Lua transpiler covering the core language constructs
 * and the @NativeName annotation.
 *
 * Each test asserts against a full output block (using trimIndent) rather than
 * individual lines, so that the expected Lua structure is clear and regressions
 * are caught as soon as the surrounding context changes.
 */
class KotlinToLuaTranspilerTest {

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

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file)
    }

    // -------------------------------------------------------------------------
    // Package
    // -------------------------------------------------------------------------

    @Test
    fun `package declaration emitted as comment`() {
        val lua = transpileSource(
            """
            package com.example
            """.trimIndent()
        )
        assertContains(lua, "-- package: com.example")
    }

    // -------------------------------------------------------------------------
    // Top-level functions
    // -------------------------------------------------------------------------

    @Test
    fun `simple top-level function`() {
        val lua = transpileSource(
            """
            fun greet(name: String): String {
                return "Hello, " + name
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function greet(name)
                return "Hello, " + name
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `top-level function with expression body`() {
        val lua = transpileSource(
            """
            fun add(a: Int, b: Int) = a + b
            """.trimIndent()
        )
        assertContains(
            lua, """
            function add(a, b)
                return a + b
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `NativeName on top-level function uses native name`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            @NativeName("AddNewModifier")
            fun addNewModifier() {}
            """.trimIndent()
        )
        assertContains(
            lua, """
            function AddNewModifier()
            end
        """.trimIndent().trim()
        )
        assertFalse(lua.contains("function addNewModifier"))
    }

    // -------------------------------------------------------------------------
    // Classes
    // -------------------------------------------------------------------------

    @Test
    fun `simple class produces table and constructor`() {
        val lua = transpileSource(
            """
            class Animal(val name: String)
            """.trimIndent()
        )
        assertContains(
            lua, """
            local Animal = {}
            Animal.__index = Animal

            function Animal:new(name)
                local self = setmetatable({}, Animal)
                self.name = name
                return self
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `class with method`() {
        val lua = transpileSource(
            """
            class Greeter(val greeting: String) {
                fun greet(name: String): String {
                    return greeting + name
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            local Greeter = {}
            Greeter.__index = Greeter

            function Greeter:new(greeting)
                local self = setmetatable({}, Greeter)
                self.greeting = greeting
                return self
            end

            function Greeter:greet(name)
                return greeting + name
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `class inheritance uses setmetatable`() {
        val lua = transpileSource(
            """
            open class Animal(val name: String)
            class Dog(name: String) : Animal(name)
            """.trimIndent()
        )
        assertContains(
            lua, """
            local Dog = setmetatable({}, {__index = Animal})
            Dog.__index = Dog

            function Dog:new(name)
                local self = Animal:new(name)
                setmetatable(self, Dog)
                return self
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `NativeName on method uses native name`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            class Unit {
                @NativeName("GetHealth")
                fun getHealth(): Int = 0
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function Unit:GetHealth()
                return 0
            end
        """.trimIndent().trim()
        )
        assertFalse(lua.contains("function Unit:getHealth"))
    }

    // -------------------------------------------------------------------------
    // Properties
    // -------------------------------------------------------------------------

    @Test
    fun `property getter generated`() {
        val lua = transpileSource(
            """
            class Foo {
                val bar: String get() = "baz"
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function Foo:getBar()
                return "baz"
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `NativeName on property getter`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            class Hero {
                @get:NativeName("GetHealth")
                var health: Int = 0
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function Hero:GetHealth()
                return self.health
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `NativeName on property setter`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            class Hero {
                @set:NativeName("SetHealth")
                var health: Int = 0
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function Hero:SetHealth(value)
                self.health = value
            end
        """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Enums
    // -------------------------------------------------------------------------

    @Test
    fun `enum class emits table with entries`() {
        val lua = transpileSource(
            """
            enum class Color { RED, GREEN, BLUE }
            """.trimIndent()
        )
        assertContains(
            lua, """
            local Color = {}

            Color.RED = "RED"
            Color.GREEN = "GREEN"
            Color.BLUE = "BLUE"
        """.trimIndent().trim()
        )
    }

    @Test
    fun `NativeName on enum entry uses native name as value`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            enum class DamageFlag {
                @NativeName("DOTA_DAMAGE_FLAG_IGNORES_MAGIC_ARMOR")
                IGNORES_MAGIC_ARMOR
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            local DamageFlag = {}

            DamageFlag.IGNORES_MAGIC_ARMOR = "DOTA_DAMAGE_FLAG_IGNORES_MAGIC_ARMOR"
        """.trimIndent().trim()
        )
    }

    @Test
    fun `enum with constructor parameter uses argument as value`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            enum class SteamUniverse(val value: Int) {
                @NativeName("Invalid")
                INVALID(0),
                @NativeName("Internal")
                INTERNAL(3),
                @NativeName("Dev")
                DEV(4),
                @NativeName("Beta")
                BETA(2),
                @NativeName("Public")
                PUBLIC(1);
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            local SteamUniverse = {}

            SteamUniverse.INVALID = 0
            SteamUniverse.INTERNAL = 3
            SteamUniverse.DEV = 4
            SteamUniverse.BETA = 2
            SteamUniverse.PUBLIC = 1
        """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Interface
    // -------------------------------------------------------------------------

    @Test
    fun `interface emits table with stubs`() {
        val lua = transpileSource(
            """
            interface Speakable {
                fun speak(): String
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            -- Interface: Speakable
            local Speakable = {}
            Speakable.__index = Speakable

            function Speakable:speak() end
        """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Object
    // -------------------------------------------------------------------------

    @Test
    fun `object declaration emits singleton table`() {
        val lua = transpileSource(
            """
            object Registry {
                val version = 1
                fun reset() {}
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            local Registry = {}

            function Registry.reset()
            end
        """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Control flow
    // -------------------------------------------------------------------------

    @Test
    fun `if-else statement`() {
        val lua = transpileSource(
            """
            fun check(x: Int) {
                if (x > 0) {
                    return
                } else {
                    return
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function check(x)
                if x > 0 then
                    return
                else
                    return
                end
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `while loop`() {
        val lua = transpileSource(
            """
            fun loop() {
                var i = 0
                while (i < 10) {
                    i = i + 1
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function loop()
                local i = 0
                while i < 10 do
                    i = i + 1
                end
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `for range loop`() {
        val lua = transpileSource(
            """
            fun countUp() {
                for (i in 0..9) {
                    println(i)
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function countUp()
                for i = 0, 9 do
                    println(i)
                end
            end
        """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Top-level property
    // -------------------------------------------------------------------------

    @Test
    fun `top-level property`() {
        val lua = transpileSource(
            """
            val VERSION = 42
            """.trimIndent()
        )
        assertContains(lua, "VERSION = 42")
    }

    // -------------------------------------------------------------------------
    // ReplaceReferencesWithLiteral
    // -------------------------------------------------------------------------

    @Test
    fun `ReplaceReferencesWithLiteral property is not emitted as Lua declaration`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.ReplaceReferencesWithLiteral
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
            import com.isycat.ktox.ReplaceReferencesWithLiteral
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
            import com.isycat.ktox.ReplaceReferencesWithLiteral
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
            import com.isycat.ktox.ReplaceReferencesWithLiteral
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
            import com.isycat.ktox.ReplaceReferencesWithLiteral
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

    // -------------------------------------------------------------------------
    // Trailing lambda
    // -------------------------------------------------------------------------

    @Test
    fun `trailing lambda is emitted as function argument with correct indentation`() {
        val lua = transpileSource(
            """
            fun test() {
                onGameEvent(DEMO_STOP) { event ->
                    assertType(event.entindex)
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test()
                onGameEvent(DEMO_STOP, function(event)
                    assertType(event.entindex)
                end)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `trailing lambda with ReplaceReferencesWithLiteral inlines correctly`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            fun test() {
                onGameEvent(DEMO_STOP) { event ->
                    assertType(event.entindex)
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test()
                onGameEvent("demo_stop", function(event)
                    assertType(event.entindex)
                end)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `nested trailing lambdas indent correctly`() {
        val lua = transpileSource(
            """
            fun test() {
                outer { x ->
                    inner { y ->
                        doThing(y)
                    }
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test()
                outer(function(x)
                    inner(function(y)
                        doThing(y)
                    end)
                end)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `inline function param handled and indented correctly`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("test_event")
            val TEST_EVENT: String = ""
            
            fun justDoingThingsOkay() {
                listenForEvent(TEST_EVENT)
                onGameEvent(TEST_EVENT) { event ->
                    assertType<EntityIndex>(event.entindex)
                }
            }
            """.trimIndent()
        )
        val expected = """
            function justDoingThingsOkay()
                listenForEvent("test_event")
                onGameEvent("test_event", function(event)
                    assertType(event.entindex)
                end)
            end
        """.trimIndent()
        assertContains(lua, expected)
    }

    @Test
    fun `events compile test successfully transpiles`() {
        val lua = transpileSource(
            """
            private fun compileTest() {
                listenToGameEvent(
                    "npc_spawned",
                    { event ->
                        assertType<EntityIndex>((event as NpcSpawned).entindex)
                    },
                    null,
                )
            
                val gameMode = GameModeTest()
                listenToGameEvent("npc_spawned", { event -> gameMode.npcSpawned(event as NpcSpawned) }, gameMode)
                onGameEvent(NPC_SPAWNED, gameMode) { event: NpcSpawned ->
                    gameMode.npcSpawned(event)
                }
            
                fireGameEvent(
                    "game_event", NpcSpawned(
                        entindex = EntityIndex(1),
                        is_respawn = 0
                    )
                )
                fireGameEventLocal(
                    "game_event", NpcSpawned(
                        entindex = EntityIndex(1),
                        is_respawn = 0
                    )
                )
            
                CustomGameEventManager.registerListener(
                    "objectd_event"
                ) { _, e ->
                    assertType<String>(e.foo)
                }
            }
            """.trimIndent()
        )
        val expected = """
            function compileTest()
                listenToGameEvent("npc_spawned", function(event)
                    assertType((event).entindex)
                end, nil)
                local gameMode = GameModeTest:new()
                listenToGameEvent("npc_spawned", function(event)
                    gameMode:npcSpawned(event)
                end, gameMode)
                onGameEvent(NPC_SPAWNED, gameMode, function(event)
                    gameMode:npcSpawned(event)
                end)
                fireGameEvent("game_event", NpcSpawned:new(EntityIndex:new(1), 0))
                fireGameEventLocal("game_event", NpcSpawned:new(EntityIndex:new(1), 0))
                CustomGameEventManager:registerListener("objectd_event", function(_, e)
                    assertType(e.foo)
                end)
            end
        """.trimIndent()
        assertContains(lua, expected)
    }

    @Test
    fun `main transpiles into script correctly`() {
        val lua = transpileSource(
            """
            private fun objectTest() {
                val playerController = Convars.commandClient
                val testClient: CDOTAPlayerController = playerController
            }
            
            fun main() {
                objectTest()
                val floaty = Convars.getFloat("blaa")
                val testFloat: Float = floaty!!
            }
            """.trimIndent()
        )
        val expected = """
            function objectTest()
                local playerController = Convars.commandClient
                local testClient = playerController
            end
            
            objectTest()
            local floaty = Convars:getFloat("blaa")
            local testFloat = floaty
        """.trimIndent()
        assertContains(lua, expected)
    }

    // -------------------------------------------------------------------------
    // LuaClassMode
    // -------------------------------------------------------------------------

    private fun transpileSource(source: String, classMode: LuaClassMode): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, classMode)
    }

    @Test
    fun `LUA_METATABLE constructor is emitted as colon new`() {
        val lua = transpileSource(
            """
            class Animal(val name: String)
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            local Animal = {}
            Animal.__index = Animal

            function Animal:new(name)
                local self = setmetatable({}, Animal)
                self.name = name
                return self
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `LUA_METATABLE constructor call is rewritten to colon new`() {
        val lua = transpileSource(
            """
            class Animal(val name: String)
            fun main() {
                val a = Animal("Woofer")
            }
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(lua, """local a = Animal:new("Woofer")""")
    }

    @Test
    fun `LUA_METATABLE inherited class uses colon new for super call`() {
        val lua = transpileSource(
            """
            open class Animal(val name: String)
            class Dog(name: String) : Animal(name)
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            function Dog:new(name)
                local self = Animal:new(name)
                setmetatable(self, Dog)
                return self
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `DOTA2_CLASS emits class-brace syntax and ignores constructor params`() {
        val lua = transpileSource(
            """
            class FireballAbility(val level: Int) {
                fun onSpellStart() {
                    val caster = getCaster()
                }
            }
            """.trimIndent(),
            LuaClassMode.DOTA2_CLASS,
        )
        assertContains(
            lua, """
            FireballAbility = class({})

            function FireballAbility:onSpellStart()
                local caster = getCaster()
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `DOTA2_CLASS emits methods correctly`() {
        val lua = transpileSource(
            """
            class Greeter {
                fun greet(name: String): String {
                    return "Hello " + name
                }
            }
            """.trimIndent(),
            LuaClassMode.DOTA2_CLASS,
        )
        assertContains(
            lua, """
            Greeter = class({})

            function Greeter:greet(name)
                return "Hello " + name
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `DOTA2_CLASS inherits with superclass argument`() {
        val lua = transpileSource(
            """
            open class Ability
            class FireballAbility : Ability()
            """.trimIndent(),
            LuaClassMode.DOTA2_CLASS,
        )
        assertContains(
            lua, """
            Ability = class({})


            FireballAbility = class({}, Ability)
        """.trimIndent().trim()
        )
    }

    @Test
    fun `DOTA2_CLASS constructor call site emits plain call`() {
        val lua = transpileSource(
            """
            class FireballAbility
            fun main() {
                val ability = FireballAbility()
            }
            """.trimIndent(),
            LuaClassMode.DOTA2_CLASS,
        )
        assertContains(
            lua, """
            FireballAbility = class({})
        """.trimIndent().trim()
        )
        assertContains(lua, """local ability = FireballAbility()""")
    }

    @Test
    fun `Dota2Class annotation per-class overrides project classMode`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.Dota2Class
            @Dota2Class
            class FireballAbility {
                fun onSpellStart() {}
            }
            class Tracker(val total: Int)
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        // @Dota2Class class uses class({}) even though project default is LUA_METATABLE
        assertContains(
            lua, """
            FireballAbility = class({})

            function FireballAbility:onSpellStart()
            end
        """.trimIndent().trim()
        )
        // Non-annotated class uses LUA_METATABLE
        assertContains(
            lua, """
            function Tracker:new(total)
                local self = setmetatable({}, Tracker)
                self.total = total
                return self
            end
        """.trimIndent().trim()
        )
    }
}
