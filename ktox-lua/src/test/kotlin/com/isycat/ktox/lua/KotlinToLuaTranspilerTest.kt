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

    private fun transpileSource(source: String, rootNamespace: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, rootNamespace = rootNamespace)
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
            Animal = {}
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
            Greeter = {}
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
            Dog = setmetatable({}, {__index = Animal})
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
        assertContains(
            lua, """
            function objectTest()
                local playerController = Convars.commandClient
                local testClient = playerController
            end

            local function main()
                objectTest()
                local floaty = Convars:getFloat("blaa")
                local testFloat = floaty
            end

            main()
        """.trimIndent().trim()
        )
    }

    @Test
    fun `defaultScript inlines body as top-level statements`() {
        val lua = transpileSource(
            """
            private fun helper() {}
            fun defaultScript() {
                helper()
                val x = 42
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function helper()
            end

            helper()
            local x = 42
        """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // LuaClassMode
    // -------------------------------------------------------------------------

    private fun transpileSource(source: String, classMode: LuaClassMode): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, classMode)
    }

    // -----------------------------------------------------------------------
    // LUA_METATABLE
    // -----------------------------------------------------------------------

    @Test
    fun `LUA_METATABLE no-param class emits global table and no-arg new, call rewrites`() {
        val lua = transpileSource(
            """
            class Animal
            fun defaultScript() {
                val a = Animal()
            }
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            Animal = {}
            Animal.__index = Animal

            function Animal:new()
                local self = setmetatable({}, Animal)
                return self
            end


            local a = Animal:new()
        """.trimIndent().trim()
        )
    }

    @Test
    fun `LUA_METATABLE single-param constructor emits field assignment and call rewrites`() {
        val lua = transpileSource(
            """
            class Animal(val name: String)
            fun defaultScript() {
                val a = Animal("Woofer")
            }
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            Animal = {}
            Animal.__index = Animal

            function Animal:new(name)
                local self = setmetatable({}, Animal)
                self.name = name
                return self
            end


            local a = Animal:new("Woofer")
        """.trimIndent().trim()
        )
    }

    @Test
    fun `LUA_METATABLE multi-param constructor emits all fields and call rewrites`() {
        val lua = transpileSource(
            """
            class Animal(val name: String, val age: Int)
            fun defaultScript() {
                val a = Animal("Woofer", 3)
            }
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            Animal = {}
            Animal.__index = Animal

            function Animal:new(name, age)
                local self = setmetatable({}, Animal)
                self.name = name
                self.age = age
                return self
            end


            local a = Animal:new("Woofer", 3)
        """.trimIndent().trim()
        )
    }

    @Test
    fun `LUA_METATABLE inherited class uses colon new for super call and call site rewrites`() {
        val lua = transpileSource(
            """
            open class Animal(val name: String)
            class Dog(name: String) : Animal(name)
            fun defaultScript() {
                val d = Dog("Rex")
            }
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            Animal = {}
            Animal.__index = Animal

            function Animal:new(name)
                local self = setmetatable({}, Animal)
                self.name = name
                return self
            end


            Dog = setmetatable({}, {__index = Animal})
            Dog.__index = Dog

            function Dog:new(name)
                local self = Animal:new(name)
                setmetatable(self, Dog)
                return self
            end


            local d = Dog:new("Rex")
        """.trimIndent().trim()
        )
    }

    @Test
    fun `LUA_METATABLE class with methods and property fields`() {
        val lua = transpileSource(
            """
            class DamageTracker {
                var total: Int = 0
                fun add(amount: Int) {
                    total = total + amount
                }
                fun getTotal(): Int = total
            }
            fun defaultScript() {
                val tracker = DamageTracker()
                tracker.add(150)
            }
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            DamageTracker = {}
            DamageTracker.__index = DamageTracker

            function DamageTracker:new()
                local self = setmetatable({}, DamageTracker)
                self.total = 0
                return self
            end

            function DamageTracker:add(amount)
                total = total + amount
            end

            function DamageTracker:getTotal()
                return total
            end


            local tracker = DamageTracker:new()
            tracker:add(150)
        """.trimIndent().trim()
        )
    }

    // -----------------------------------------------------------------------
    // DOTA2_CLASS
    // -----------------------------------------------------------------------

    @Test
    fun `DOTA2_CLASS emits class-brace syntax, ignores constructor params, colon methods`() {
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
    fun `DOTA2_CLASS class definition and constructor call in same output`() {
        val lua = transpileSource(
            """
            class FireballAbility {
                fun onSpellStart() {
                    val caster = getCaster()
                }
            }
            fun defaultScript() {
                val ability = FireballAbility()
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


            local ability = FireballAbility()
        """.trimIndent().trim()
        )
    }

    // -----------------------------------------------------------------------
    // @Dota2Class per-class annotation
    // -----------------------------------------------------------------------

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
            fun defaultScript() {
                val t = Tracker(0)
            }
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            FireballAbility = class({})

            function FireballAbility:onSpellStart()
            end


            Tracker = {}
            Tracker.__index = Tracker

            function Tracker:new(total)
                local self = setmetatable({}, Tracker)
                self.total = total
                return self
            end


            local t = Tracker:new(0)
        """.trimIndent().trim()
        )
    }

    @Test
    fun `Dota2Class on superclass enforces DOTA2_CLASS on subclass`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.Dota2Class
            @Dota2Class
            open class BaseAbility
            class FireballAbility : BaseAbility()
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            BaseAbility = class({})


            FireballAbility = class({}, BaseAbility)
        """.trimIndent().trim()
        )
    }

    @Test
    fun `Dota2Class propagates transitively through inheritance chain`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.Dota2Class
            @Dota2Class
            open class BaseAbility
            open class TargetedAbility : BaseAbility()
            class FireballAbility : TargetedAbility()
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            BaseAbility = class({})


            TargetedAbility = class({}, BaseAbility)


            FireballAbility = class({}, TargetedAbility)
        """.trimIndent().trim()
        )
    }

    @Test
    fun `LUA_METATABLE super constructor call args are transpiled correctly`() {
        val lua = transpileSource(
            """
            open class Animal(val name: String, val age: Int)
            class Dog(name: String, age: Int) : Animal(name, age)
            fun defaultScript() {
                val d = Dog("Rex", 3)
            }
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            Animal = {}
            Animal.__index = Animal

            function Animal:new(name, age)
                local self = setmetatable({}, Animal)
                self.name = name
                self.age = age
                return self
            end


            Dog = setmetatable({}, {__index = Animal})
            Dog.__index = Dog

            function Dog:new(name, age)
                local self = Animal:new(name, age)
                setmetatable(self, Dog)
                return self
            end


            local d = Dog:new("Rex", 3)
        """.trimIndent().trim()
        )
    }

    // -----------------------------------------------------------------------
    // @Dota2Class on interface — propagation
    // -----------------------------------------------------------------------

    @Test
    fun `Dota2Class on interface enforces DOTA2_CLASS on implementing class`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.Dota2Class
            @Dota2Class
            interface IDotaAbility {
                fun onSpellStart()
            }
            class FireballAbility : IDotaAbility {
                override fun onSpellStart() {
                    val caster = getCaster()
                }
            }
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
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
    fun `Dota2Class on interface propagates transitively through class hierarchy`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.Dota2Class
            @Dota2Class
            interface IDotaAbility
            open class BaseAbility : IDotaAbility
            class FireballAbility : BaseAbility()
            """.trimIndent(),
            LuaClassMode.LUA_METATABLE,
        )
        assertContains(
            lua, """
            BaseAbility = class({})


            FireballAbility = class({}, BaseAbility)
        """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Multi-file require support
    // -------------------------------------------------------------------------

    @Test
    fun `import of project class emits require call`() {
        val lua = transpileSource(
            """
            import com.example.util.Utils
            fun doThing() {
                Utils.help()
            }
            """.trimIndent()
        )
        assertContains(lua, """require("com/example/util/Utils")""")
    }

    @Test
    fun `import with alias emits bare require without local binding`() {
        val lua = transpileSource(
            """
            import com.example.util.Utils as U
            fun doThing() {
                U.help()
            }
            """.trimIndent()
        )
        assertContains(lua, """require("com/example/util/Utils")""")
        assertFalse(lua.contains("local U ="), "alias should not produce a local binding")
    }

    @Test
    fun `kotlin stdlib import does not emit require`() {
        val lua = transpileSource(
            """
            import kotlin.collections.List
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("require("), "stdlib import should not emit require")
    }

    @Test
    fun `ktox annotation import does not emit require`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.NativeName
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("require("), "annotation import should not emit require")
    }

    @Test
    fun `java stdlib import does not emit require`() {
        val lua = transpileSource(
            """
            import java.util.ArrayList
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("require("), "java import should not emit require")
    }

    @Test
    fun `wildcard import does not emit require`() {
        val lua = transpileSource(
            """
            import com.example.util.*
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("require("), "wildcard import should not emit require")
    }

    @Test
    fun `multiple project imports emit multiple require calls`() {
        val lua = transpileSource(
            """
            import com.example.math.Calculator
            import com.example.io.Logger
            fun run() {
                val c = Calculator()
                val l = Logger()
            }
            """.trimIndent()
        )
        assertContains(lua, """require("com/example/math/Calculator")""")
        assertContains(lua, """require("com/example/io/Logger")""")
    }

    @Test
    fun `require lines appear before declarations`() {
        val lua = transpileSource(
            """
            import com.example.util.Helper
            fun doThing() {}
            """.trimIndent()
        )
        val requireIdx = lua.indexOf("require(")
        val funcIdx = lua.indexOf("function doThing")
        assert(requireIdx < funcIdx) {
            "require() should appear before function declarations"
        }
    }

    // -------------------------------------------------------------------------
    // rootNamespace – require path stripping
    // -------------------------------------------------------------------------

    @Test
    fun `rootNamespace strips prefix from require path`() {
        val lua = transpileSource(
            """
            import com.example.math.Calculator
            fun run() {}
            """.trimIndent(),
            rootNamespace = "com.example",
        )
        assertContains(lua, """require("math/Calculator")""")
    }

    @Test
    fun `rootNamespace does not strip imports outside the namespace`() {
        val lua = transpileSource(
            """
            import com.example.math.Calculator
            import com.other.Lib
            fun run() {}
            """.trimIndent(),
            rootNamespace = "com.example",
        )
        assertContains(lua, """require("math/Calculator")""")
        assertContains(lua, """require("com/other/Lib")""")
    }

    @Test
    fun `rootNamespace exact match strips everything leaving just class name`() {
        val lua = transpileSource(
            """
            import com.example.Main
            fun run() {}
            """.trimIndent(),
            rootNamespace = "com.example",
        )
        assertContains(lua, """require("Main")""")
    }

    @Test
    fun `empty rootNamespace emits full require path`() {
        val lua = transpileSource(
            """
            import com.example.math.Calculator
            fun run() {}
            """.trimIndent(),
            rootNamespace = "",
        )
        assertContains(lua, """require("com/example/math/Calculator")""")
    }

    // -------------------------------------------------------------------------
    // Null-safe chain desugaring  (?. and ?:)
    // -------------------------------------------------------------------------

    @Test
    fun `null-safe chain with elvis on local val`() {
        val lua = transpileSource(
            """
            fun test() {
                val r = aaa?.bbb?.replace("a", "b") ?: "nothing!"
            }
            """.trimIndent()
        )
        assertContains(lua, "local r")
        assertContains(lua, "do")
        assertContains(lua, "local __t0 = aaa")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0.bbb or nil")
        assertContains(lua, """local __t2 = (__t1 ~= nil) and __t1:replace("a", "b") or nil""")
        assertContains(lua, "if __t2 ~= nil then")
        assertContains(lua, "r = __t2")
        assertContains(lua, """r = "nothing!"""")
        assertContains(lua, "end")
    }

    @Test
    fun `null-safe chain without elvis on local val`() {
        val lua = transpileSource(
            """
            fun test() {
                val r = a?.b?.c
            }
            """.trimIndent()
        )
        assertContains(lua, "local r")
        assertContains(lua, "do")
        assertContains(lua, "local __t0 = a")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0.b or nil")
        assertContains(lua, "local __t2 = (__t1 ~= nil) and __t1.c or nil")
        assertContains(lua, "r = __t2")
        // No if/else: no elvis
        assertFalse(lua.contains("if __t2 ~= nil"), "no elvis should produce no if block")
    }

    @Test
    fun `null-safe chain with call and property access and elvis`() {
        val lua = transpileSource(
            """
            fun test() {
                val r = a?.b()?.c ?: 0
            }
            """.trimIndent()
        )
        assertContains(lua, "local __t0 = a")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0:b() or nil")
        assertContains(lua, "local __t2 = (__t1 ~= nil) and __t1.c or nil")
        assertContains(lua, "if __t2 ~= nil then")
        assertContains(lua, "r = __t2")
        assertContains(lua, "r = 0")
    }

    @Test
    fun `null-safe chain with function call root`() {
        val lua = transpileSource(
            """
            fun test() {
                val r = getThing()?.name?.replace("x", "y")
            }
            """.trimIndent()
        )
        assertContains(lua, "local __t0 = getThing()")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0.name or nil")
        assertContains(lua, """local __t2 = (__t1 ~= nil) and __t1:replace("x", "y") or nil""")
        assertContains(lua, "r = __t2")
    }

    @Test
    fun `null-safe chain with parenthesized root and elvis`() {
        val lua = transpileSource(
            """
            fun test() {
                val r = (aaa + bbb)?.toString() ?: "?"
            }
            """.trimIndent()
        )
        assertContains(lua, "local __t0 = (aaa + bbb)")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0:toString() or nil")
        assertContains(lua, "if __t1 ~= nil then")
        assertContains(lua, "r = __t1")
        assertContains(lua, """r = "?"""")
    }

    @Test
    fun `null-safe chain in single-arg call statement`() {
        val lua = transpileSource(
            """
            fun test() {
                print(aaa?.bbb?.replace("a", "b") ?: "nothing!")
            }
            """.trimIndent()
        )
        assertContains(lua, "do")
        assertContains(lua, "local __t0 = aaa")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0.bbb or nil")
        assertContains(lua, """local __t2 = (__t1 ~= nil) and __t1:replace("a", "b") or nil""")
        assertContains(lua, "if __t2 ~= nil then")
        assertContains(lua, "print(__t2)")
        assertContains(lua, """print("nothing!")""")
    }
}

