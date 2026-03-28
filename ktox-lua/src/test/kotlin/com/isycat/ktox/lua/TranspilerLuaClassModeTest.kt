package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

class TranspilerLuaClassModeTest {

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
    fun `LUA_METATABLE no-param class emits global table and no-arg new, call rewrites`() {
        val lua = transpileSource(
            """
            class Animal
            fun defaultScript() {
                val a = Animal()
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            Animal = {}
            Animal.__index = Animal

            function Animal:new()
                local self = setmetatable({}, Animal)
                return self
            end

            function Animal:toString()
                local mt = getmetatable(self)
                setmetatable(self, nil)
                local s = tostring(self)
                setmetatable(self, mt)
                return "Animal@" .. (s:match(": (.+)${'$'}") or s)
            end
            Animal.__tostring = function(a) return a:toString() end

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

            function Animal:toString()
                local mt = getmetatable(self)
                setmetatable(self, nil)
                local s = tostring(self)
                setmetatable(self, mt)
                return "Animal@" .. (s:match(": (.+)${'$'}") or s)
            end
            Animal.__tostring = function(a) return a:toString() end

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
            """.trimIndent()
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

            function Animal:toString()
                local mt = getmetatable(self)
                setmetatable(self, nil)
                local s = tostring(self)
                setmetatable(self, mt)
                return "Animal@" .. (s:match(": (.+)${'$'}") or s)
            end
            Animal.__tostring = function(a) return a:toString() end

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
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@class Animal
            ---@field name string
            Animal = {}
            Animal.__index = Animal

            function Animal:new(name)
                local self = setmetatable({}, Animal)
                self.name = name
                return self
            end

            function Animal:toString()
                local mt = getmetatable(self)
                setmetatable(self, nil)
                local s = tostring(self)
                setmetatable(self, mt)
                return "Animal@" .. (s:match(": (.+)${'$'}") or s)
            end
            Animal.__tostring = function(a) return a:toString() end

            ---@class Dog : Animal
            Dog = setmetatable({}, {__index = Animal})
            Dog.__index = Dog

            function Dog:new(name)
                local self = Animal:new(name)
                setmetatable(self, Dog)
                return self
            end

            function Dog:toString()
                local mt = getmetatable(self)
                setmetatable(self, nil)
                local s = tostring(self)
                setmetatable(self, mt)
                return "Dog@" .. (s:match(": (.+)${'$'}") or s)
            end
            Dog.__tostring = function(a) return a:toString() end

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
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@class DamageTracker
            ---@field total number
            DamageTracker = {}
            DamageTracker.__index = DamageTracker

            function DamageTracker:new()
                local self = setmetatable({}, DamageTracker)
                self.total = 0
                return self
            end

            ---@param amount number
            function DamageTracker:add(amount)
                self.total = self.total + amount
            end

            ---@return number
            function DamageTracker:getTotal()
                return self.total
            end

            function DamageTracker:toString()
                local mt = getmetatable(self)
                setmetatable(self, nil)
                local s = tostring(self)
                setmetatable(self, mt)
                return "DamageTracker@" .. (s:match(": (.+)${'$'}") or s)
            end
            DamageTracker.__tostring = function(a) return a:toString() end

            local tracker = DamageTracker:new()
            tracker:add(150)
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
            """.trimIndent()
        )
        assertContains(
            lua, """
            ---@class Animal
            ---@field name string
            ---@field age number
            Animal = {}
            Animal.__index = Animal

            function Animal:new(name, age)
                local self = setmetatable({}, Animal)
                self.name = name
                self.age = age
                return self
            end

            function Animal:toString()
                local mt = getmetatable(self)
                setmetatable(self, nil)
                local s = tostring(self)
                setmetatable(self, mt)
                return "Animal@" .. (s:match(": (.+)${'$'}") or s)
            end
            Animal.__tostring = function(a) return a:toString() end

            ---@class Dog : Animal
            Dog = setmetatable({}, {__index = Animal})
            Dog.__index = Dog

            function Dog:new(name, age)
                local self = Animal:new(name, age)
                setmetatable(self, Dog)
                return self
            end

            function Dog:toString()
                local mt = getmetatable(self)
                setmetatable(self, nil)
                local s = tostring(self)
                setmetatable(self, mt)
                return "Dog@" .. (s:match(": (.+)${'$'}") or s)
            end
            Dog.__tostring = function(a) return a:toString() end

            local d = Dog:new("Rex", 3)
        """.trimIndent().trim()
        )
    }
}
