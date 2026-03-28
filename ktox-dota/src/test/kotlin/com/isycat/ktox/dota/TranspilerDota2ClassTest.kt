package com.isycat.ktox.dota

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

class TranspilerDota2ClassTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-dota-test").toFile()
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

    @Test
    fun `DOTA2_CLASS emits class-brace syntax, ignores constructor params, colon methods`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.dota.Dota2Class
            @Dota2Class
            class FireballAbility(val level: Int) {
                fun onSpellStart() {
                    val caster = getCaster()
                }
            }
            """.trimIndent()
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
            import com.isycat.ktox.dota.Dota2Class
            @Dota2Class
            open class Ability
            class FireballAbility : Ability()
            """.trimIndent()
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
            import com.isycat.ktox.dota.Dota2Class
            @Dota2Class
            class FireballAbility {
                fun onSpellStart() {
                    val caster = getCaster()
                }
            }
            fun defaultScript() {
                val ability = FireballAbility()
            }
            """.trimIndent()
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
    fun `Dota2Class annotation per-class overrides default`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.dota.Dota2Class
            @Dota2Class
            class FireballAbility {
                fun onSpellStart() {}
            }
            class Tracker(val total: Int)
            fun defaultScript() {
                val t = Tracker(0)
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            FireballAbility = class({})

            function FireballAbility:onSpellStart()
            end


            ---@class Tracker
            ---@field total number
            Tracker = {}
            Tracker.__index = Tracker

            function Tracker:new(total)
                local self = setmetatable({}, Tracker)
                self.total = total
                return self
            end

            function Tracker:toString()
                local mt = getmetatable(self)
                setmetatable(self, nil)
                local s = tostring(self)
                setmetatable(self, mt)
                return "Tracker@" .. (s:match(": (.+)${'$'}") or s)
            end
            Tracker.__tostring = function(a) return a:toString() end

            local t = Tracker:new(0)
        """.trimIndent().trim()
        )
    }

    @Test
    fun `Dota2Class on superclass enforces DOTA2_CLASS on subclass`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.dota.Dota2Class
            @Dota2Class
            open class BaseAbility
            class FireballAbility : BaseAbility()
            """.trimIndent()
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
            import com.isycat.ktox.dota.Dota2Class
            @Dota2Class
            open class BaseAbility
            open class TargetedAbility : BaseAbility()
            class FireballAbility : TargetedAbility()
            """.trimIndent()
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
    fun `Dota2Class on interface enforces DOTA2_CLASS on implementing class`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.dota.Dota2Class
            @Dota2Class
            interface IDotaAbility {
                fun onSpellStart()
            }
            class FireballAbility : IDotaAbility {
                override fun onSpellStart() {
                    val caster = getCaster()
                }
            }
            """.trimIndent()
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
            import com.isycat.ktox.dota.Dota2Class
            @Dota2Class
            interface IDotaAbility
            open class BaseAbility : IDotaAbility
            class FireballAbility : BaseAbility()
            """.trimIndent()
        )
        assertContains(
            lua, """
            BaseAbility = class({})


            FireballAbility = class({}, BaseAbility)
        """.trimIndent().trim()
        )
    }
}
