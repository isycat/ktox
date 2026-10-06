package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerClassTest {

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
            ---@class Greeter
            ---@field greeting string
            Greeter = {}
            Greeter.__index = Greeter

            function Greeter:new(greeting)
                local self = setmetatable({}, Greeter)
                self.greeting = greeting
                return self
            end

            ---@param name string
            ---@return string
            function Greeter:greet(name)
                return self.greeting .. name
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
            Dog = setmetatable({}, ktox_extends(Animal, "Animal"))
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
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.TranspileBehavior
            class Unit {
                @NativeName("GetHealth", TranspileBehavior.NORMAL)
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
            import com.isycat.ktox.annotations.NativeName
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
            import com.isycat.ktox.annotations.NativeName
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

    @Test
    fun `enum class emits table with entries`() {
        val lua = transpileSource(
            """
            enum class Color { RED, GREEN, BLUE }
            """.trimIndent()
        )
        assertContains(
            lua, """
            Color = {}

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
            import com.isycat.ktox.annotations.NativeName
            enum class DamageFlag {
                @NativeName("DOTA_DAMAGE_FLAG_IGNORES_MAGIC_ARMOR")
                IGNORES_MAGIC_ARMOR
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            DamageFlag = {}

            DamageFlag.IGNORES_MAGIC_ARMOR = "DOTA_DAMAGE_FLAG_IGNORES_MAGIC_ARMOR"
        """.trimIndent().trim()
        )
    }

    @Test
    fun `enum with constructor parameter uses argument as value`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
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
            SteamUniverse = {}

            SteamUniverse.INVALID = 0
            SteamUniverse.INTERNAL = 3
            SteamUniverse.DEV = 4
            SteamUniverse.BETA = 2
            SteamUniverse.PUBLIC = 1
        """.trimIndent().trim()
        )
    }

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
            Speakable = {}
            Speakable.__index = Speakable
            Speakable.__ktox_class_name = "Speakable"

            function Speakable:speak() end
        """.trimIndent().trim()
        )
    }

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
        // Objects are global singletons (no `local`) so they are accessible from other files.
        assertContains(
            lua, """
            Registry = {}
            function Registry:toString() return "Registry" end
            setmetatable(Registry, { __tostring = function(a) return a:toString() end })

            Registry.version = 1

            function Registry.reset()
            end
        """.trimIndent().trim()
        )
        assertFalse(lua.contains("local Registry"))
    }

    @Test
    fun `object method call uses dot syntax`() {
        val lua = transpileSource(
            """
            object Counter {
                var count = 0
                fun increment() { count++ }
                fun getCount(): Int = count
            }
            fun test(): Int = Counter.getCount()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return Counter.getCount()
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("Counter:getCount()"))
    }

    @Test
    fun `companion object emits static members on class table`() {
        val lua = transpileSource(
            """
            class MyClass(val value: Int) {
                companion object {
                    val TAG = "MyClass"
                    fun create(v: Int): MyClass = MyClass(v)
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            MyClass.TAG = "MyClass"

            ---@param v number
            ---@return MyClass
            function MyClass.create(v)
                return MyClass:new(v)
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("local MyClass = {}"))
    }

    @Test
    fun `companion object call uses dot syntax`() {
        val lua = transpileSource(
            """
            class Factory {
                companion object {
                    fun build(): Factory = Factory()
                }
            }
            fun test(): Factory = Factory.build()
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return Factory.build()
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("Factory:build()"))
    }

    @Test
    fun `data class emits equals toString copy componentN`() {
        val lua = transpileSource(
            """
            data class Point(val x: Int, val y: Int)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function Point:equals(other)
                if type(other) ~= "table" then return false end
                local __mt = getmetatable(other)
                if __mt ~= nil and __mt ~= Point and not (type(__mt) == "table" and __mt.__index == Point) then return false end
                return self.x == other.x and self.y == other.y
            end
            Point.__eq = function(a, b) return a:equals(b) end
            function Point:toString()
                return "Point(" .. "x=" .. ktox_tostring(self.x) .. ", " .. "y=" .. ktox_tostring(self.y) .. ")"
            end
            Point.__tostring = function(a) return a:toString() end
            function Point:copy(x, y)
                if x == nil then x = self.x end
                if y == nil then y = self.y end
                return Point:new(x, y)
            end
            function Point:hashCode()
                local h = ktox_hashCode(self.x)
                h = ktox_wrap32(ktox_imul(h, 31) + ktox_hashCode(self.y))
                return h
            end
            function Point:component1()
                return self.x
            end
            function Point:component2()
                return self.y
            end
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `data class copy fills nil fields from self`() {
        val lua = transpileSource(
            """
            data class Point(val x: Int, val y: Int)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function Point:copy(x, y)
                if x == nil then x = self.x end
                if y == nil then y = self.y end
                return Point:new(x, y)
            end
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `data class toString includes class name and field values`() {
        val lua = transpileSource(
            """
            data class Point(val x: Int, val y: Int)
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function Point:toString()
                return "Point(" .. "x=" .. ktox_tostring(self.x) .. ", " .. "y=" .. ktox_tostring(self.y) .. ")"
            end
            Point.__tostring = function(a) return a:toString() end
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `data class does not override explicitly defined methods`() {
        val lua = transpileSource(
            """
            data class Item(val name: String) {
                override fun toString(): String = "Item[${'$'}{this.name}]"
                override fun equals(other: Any?): Boolean = other is Item && this.name == other.name
            }
            """.trimIndent()
        )
        // Custom toString() is in the body: data class must NOT emit a second toString function
        val toStringCount = lua.split("function Item:toString()").size - 1
        assert(toStringCount == 1) { "Expected exactly 1 Item:toString() but found $toStringCount in:\n$lua" }
        // Custom equals() is in the body: data class must NOT emit a second equals function
        val equalsCount = lua.split("function Item:equals(").size - 1
        assert(equalsCount == 1) { "Expected exactly 1 Item:equals() but found $equalsCount in:\n$lua" }
        // copy() and componentN() should still be generated
        assertContains(
            lua,
            """
            function Item:copy(name)
                if name == nil then name = self.name end
                return Item:new(name)
            end
            function Item:hashCode()
                local h = ktox_hashCode(self.name)
                return h
            end
            function Item:component1()
                return self.name
            end
            """.trimIndent().trim(),
        )
    }

    // -------------------------------------------------------------------------
    // init {} block
    // -------------------------------------------------------------------------

    @Test
    fun `init block body is emitted inside the constructor`() {
        val lua = transpileSource(
            """
            class Counter {
                var count: Int = 0
                init {
                    count = 42
                }
            }
            """.trimIndent(),
        )
        // The init block statement should appear inside the constructor, before `return self`
        assertContains(
            lua,
            """
            function Counter:new()
                local self = setmetatable({}, Counter)
                self.count = 0
                self.count = 42
                return self
            end
            """.trimIndent().trim(),
        )
        val constructorIdx = lua.indexOf("function Counter:new(")
        val initIdx = lua.indexOf("count = 42")
        assert(constructorIdx >= 0) { "Expected Counter:new() constructor" }
        assert(initIdx >= 0) { "Expected init block body in output" }
        assert(initIdx > constructorIdx) { "init block body should be inside the constructor" }
    }

    @Test
    fun `init block with multiple statements is emitted in order`() {
        val lua = transpileSource(
            """
            class Foo {
                var a: Int = 0
                var b: Int = 0
                init {
                    a = 1
                    b = 2
                }
            }
            """.trimIndent(),
        )
        val aIdx = lua.indexOf("a = 1")
        val bIdx = lua.indexOf("b = 2")
        assert(aIdx >= 0 && bIdx >= 0) { "Expected both init block statements" }
        assert(aIdx < bIdx) { "Statements should appear in order" }
    }

    // ── Object singleton call-site: dot vs colon ──────────────────────────────

    @Test
    fun `same-file object method call uses dot syntax`() {
        val lua = transpileSource(
            """
            object Config {
                fun getValue(): String = "ok"
            }
            fun test() {
                val v = Config.getValue()
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function test()
                local v = Config.getValue()
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("Config:getValue()"), "object method must NOT use colon syntax")
    }

    @Test
    fun `cross-file object method call uses dot syntax`() {
        val sharedFile = File(tempDir, "Shared.kt").apply {
            writeText(
                """
                object AddonInfo {
                    const val NAME = "ktoxtest"
                    fun getWelcomeMessage(): String = "Hello from ${'$'}NAME!"
                }
                """.trimIndent(),
            )
        }
        val mainFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                fun main() {
                    println(AddonInfo.getWelcomeMessage())
                }
                """.trimIndent(),
            )
        }
        val lua = transpiler.transpile(mainFile, allSourceFiles = listOf(sharedFile, mainFile))
        assertContains(
            lua,
            """
            local function main()
                println(AddonInfo.getWelcomeMessage())
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("AddonInfo:getWelcomeMessage()"), "cross-file object method must NOT use colon syntax")
    }

    @Test
    fun `bare access to custom-getter property inside class method routes through getter`() {
        // Regression guard: a property with a custom getter body must be accessed via
        // self:getXxx() when read bare inside a class method — NOT via self.xxx (direct field).
        val lua = transpileSource(
            """
            class Foo {
                var counter: Int
                    get() { return 0 }
                    set(value) { println(value) }
                val computed: Int get() = 42
                fun test(): Int {
                    val c = counter
                    counter = 5
                    val v = computed
                    return c + v
                }
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function Foo:test()
                local c = self:getCounter()
                self:setCounter(5)
                local v = self:getComputed()
                return ktox_wrap32(c + v)
            end
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `bare access to boolean custom-getter property inside class method routes through getter`() {
        // Boolean properties with custom getter/setter bodies use getXxx()/setXxx() naming,
        // exactly like non-boolean properties — there is no special isXxx() shortcut for
        // source-defined custom getters (only @get:NativeName can produce isXxx names).
        val lua = transpileSource(
            """
            class Foo {
                var isActive: Boolean
                    get() = false
                    set(value) { println(value) }
                fun test() {
                    val a = isActive
                    isActive = true
                }
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function Foo:test()
                local a = self:getIsActive()
                self:setIsActive(true)
            end
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `plain property without getter or setter in class body is direct field access`() {
        // Plain properties (no custom getter/setter body, no @NativeName) MUST remain direct
        // field access — this is the counter-example that must never regress.
        val lua = transpileSource(
            """
            class Foo {
                var plainProp: String = "hello"
                fun test() {
                    val p = plainProp
                    plainProp = "world"
                }
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function Foo:test()
                local p = self.plainProp
                self.plainProp = "world"
            end
            """.trimIndent().trim(),
        )
    }
}
