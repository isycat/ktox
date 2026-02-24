package com.isycat.ktox.lua

import com.isycat.ktox.lua.LuaClassMode
import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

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
        return transpiler.transpile(file)
    }

    private fun transpileSource(source: String, rootNamespace: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, rootNamespace = rootNamespace)
    }

    private fun transpileSource(source: String, classMode: LuaClassMode): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, classMode)
    }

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
}
