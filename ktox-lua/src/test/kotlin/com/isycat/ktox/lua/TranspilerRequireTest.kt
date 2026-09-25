package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class TranspilerRequireTest {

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
    fun `import of project class emits require call`() {
        val lua = transpileSource(
            """
            import com.example.util.Utils
            fun doThing() {
                Utils.help()
            }
            """.trimIndent()
        )
        assertContains(lua, """
            ktox_require("com/example/util/Utils")
            
            function doThing()
                Utils:help()
            end
        """.trimIndent())
    }

    @Test
    fun `require path for a class sharing a file resolves to that file not its FQN`() {
        // WaveState does not live alone in WaveState.kt — it shares GameConfig.kt with
        // GameConfig.  The symbol index (built by the transpile WorkAction) must map every
        // top-level declaration to the file that actually contains it, so a consumer
        // importing WaveState requires GameConfig, not the non-existent FQN-derived
        // shared/WaveState.
        val defFile = File(tempDir, "GameConfig.kt").apply {
            writeText(
                """
                package shared
                object GameConfig { val max = 3 }
                data class WaveState(val score: Int)
                """.trimIndent()
            )
        }
        val index = transpiler.buildSymbolIndex(listOf(defFile), sourceDirs = listOf(tempDir))
        assertEquals("GameConfig", index["shared.WaveState"], "WaveState must map to its containing file")
        assertEquals("GameConfig", index["shared.GameConfig"], "GameConfig must map to its containing file")

        // And require emission honours that mapping.
        val lua = transpileSourceWithIndex(
            """
            package app
            import shared.WaveState
            fun make(): WaveState = WaveState(0)
            """.trimIndent(),
            symbolIndex = index,
        )
        assertContains(lua, """ktox_require("GameConfig")""")
        assertFalse(
            lua.contains("""ktox_require("shared/WaveState")"""),
            "must not require a non-existent WaveState file, got:\n$lua",
        )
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
        assertContains(lua, """
            ktox_require("com/example/util/Utils")
            
            function doThing()
                U:help()
            end
        """.trimIndent())
        assertFalse(lua.contains("local U ="), "alias should not produce a local binding")
    }

    @Test
    fun `kotlin stdlib import does not emit project require`() {
        val lua = transpileSource(
            """
            import kotlin.collections.List
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_require("), "stdlib import should not emit ktox_require for the package")
    }

    @Test
    fun `ktox annotation import does not emit project require`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_require("), "annotation import should not emit ktox_require")
    }

    @Test
    fun `java stdlib import does not emit project require`() {
        val lua = transpileSource(
            """
            import java.util.ArrayList
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_require("), "java import should not emit ktox_require")
    }

    @Test
    fun `wildcard import does not emit project require`() {
        val lua = transpileSource(
            """
            import com.example.util.*
            fun doThing() {}
            """.trimIndent()
        )
        assertFalse(lua.contains("ktox_require("), "wildcard import should not emit ktox_require")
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
        assertContains(lua, """
            ktox_require("com/example/math/Calculator")
            ktox_require("com/example/io/Logger")
            
            function run()
                local c = Calculator:new()
                local l = Logger:new()
            end
        """.trimIndent())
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

    @Test
    fun `rootNamespace strips prefix from require path`() {
        val lua = transpileSource(
            """
            import com.example.math.Calculator
            fun run() {}
            """.trimIndent(),
            rootNamespace = "com.example",
        )
        assertContains(lua, """
            ktox_require("math/Calculator")
            
            function run()
            end
        """.trimIndent())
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
        assertContains(lua, """
            ktox_require("math/Calculator")
            ktox_require("com/other/Lib")
            
            function run()
            end
        """.trimIndent())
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
        assertContains(lua, """
            ktox_require("Main")
            
            function run()
            end
        """.trimIndent())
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
        assertContains(lua, """
            ktox_require("com/example/math/Calculator")
            
            function run()
            end
        """.trimIndent())
    }

    // -------------------------------------------------------------------------
    // Symbol index - function import remapping
    // -------------------------------------------------------------------------

    private fun transpileSourceWithIndex(source: String, symbolIndex: Map<String, String>): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, symbolIndex = symbolIndex, allSourceFiles = listOf(file))
    }

    @Test
    fun `function import is remapped to its containing file via symbol index`() {
        val index = mapOf(
            "com.example.features.demoControlFlow" to "features/ControlFlowDemo",
        )
        val lua = transpileSourceWithIndex(
            """
            import com.example.features.demoControlFlow
            fun run() {
                demoControlFlow()
            }
            """.trimIndent(),
            symbolIndex = index,
        )
        assertContains(lua, """
            ktox_require("features/ControlFlowDemo")
            
            function run()
                demoControlFlow()
            end
        """.trimIndent())
        assertFalse(lua.contains("""require("features/demoControlFlow")"""),
            "should not require the function name as a file")
        assertFalse(lua.contains("""ktox_require("features/demoControlFlow")"""),
            "should not ktox_require the function name as a file")
    }

    @Test
    fun `two imports from the same file emit only one require`() {
        val index = mapOf(
            "com.example.features.demoControlFlow" to "features/ControlFlowDemo",
            "com.example.features.demoStringTemplate" to "features/ControlFlowDemo",
        )
        val lua = transpileSourceWithIndex(
            """
            import com.example.features.demoControlFlow
            import com.example.features.demoStringTemplate
            fun run() {}
            """.trimIndent(),
            symbolIndex = index,
        )
        val count = lua.lines().count { it.trim() == """ktox_require("features/ControlFlowDemo")""" }
        assert(count == 1) { "Expected exactly 1 require, got $count" }
    }

    @Test
    fun `class import and function import from same file deduplicate to one require`() {
        val index = mapOf(
            "com.example.features.Animal" to "features/Animal",
            "com.example.features.demoInheritance" to "features/Animal",
        )
        val lua = transpileSourceWithIndex(
            """
            import com.example.features.Animal
            import com.example.features.demoInheritance
            fun run() {}
            """.trimIndent(),
            symbolIndex = index,
        )
        val count = lua.lines().count { it.trim() == """ktox_require("features/Animal")""" }
        assert(count == 1) { "Expected exactly 1 require, got $count" }
    }

    @Test
    fun `import from skipped package does not emit ktox_require`() {
        val testFile = File(tempDir, "Test.kt")
        val lua = transpiler.transpile(
            testFile.apply {
                writeText(
                    """
                    package com.isycat.dota
                    import com.isycat.ktox.annotations.NativeName
                    fun doThing() {}
                    """.trimIndent()
                )
            },
            skipRequirePackages = setOf("com.isycat.ktox."),
            allSourceFiles = listOf(testFile)
        )
        assertFalse(lua.contains("""ktox_require("com/isycat/ktox/annotations/NativeName")"""))
    }

    @Test
    fun `wildcard import from skipped package does not emit ktox_require`() {
        val lua = transpiler.transpile(
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    package com.isycat.dota
                    import com.isycat.dota.lua.*
                    fun doThing() {}
                    """.trimIndent()
                )
            },
            skipRequirePackages = setOf("com.isycat.dota.lua"),
            allSourceFiles = listOf(File(tempDir, "Test.kt"))
        )
        assertFalse(lua.contains("""ktox_require("com/isycat/dota/lua")"""))
    }

    @Test
    fun `import from dependency with NativeName uses native name`() {
        val dependencyFile = File(tempDir, "Base.kt").apply {
            writeText(
                """
                package lua
                import com.isycat.ktox.annotations.NativeName
                class Base {
                    @get:NativeName("GetHealth")
                    @set:NativeName("SetHealth")
                    var health: Int = 100
                }
                """.trimIndent()
            )
        }

        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import lua.Base
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.TranspileBehavior
                
                @NativeName("PoTayToeHaver", TranspileBehavior.NORMAL)
                class PotatoHaver {
                    @NativeName("poTayToe")
                    var potato: String = "potato"
                }
                
                fun test(b: Base, p: PotatoHaver) {
                    val h = b.health
                    b.health = 200
                    val x = p.potato
                    p.potato = "poTayToe"
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile, dependencyFile)
        )

        assertContains(
            lua,
            """
            ktox_require("lua/Base")
            
            ---@class PoTayToeHaver
            ---@field poTayToe string
            PoTayToeHaver = {}
            PoTayToeHaver.__index = PoTayToeHaver

            function PoTayToeHaver:new()
                local self = setmetatable({}, PoTayToeHaver)
                self.poTayToe = "potato"
                return self
            end

            function PoTayToeHaver:toString()
                return "PotatoHaver"
            end
            PoTayToeHaver.__tostring = function(a) return a:toString() end
            PoTayToeHaver.__ktox_class_name = "PoTayToeHaver"

            ---@param b Base
            ---@param p PotatoHaver
            function test(b, p)
                local h = b:GetHealth()
                b:SetHealth(200)
                local x = p.poTayToe
                p.poTayToe = "poTayToe"
            end
        """.trimIndent(),
        )
    }

    @Test
    fun `property assignment with NativeName setter uses native name`() {
        val dependencyFile = File(tempDir, "Base.kt").apply {
            writeText(
                """
                package lua
                import com.isycat.ktox.annotations.NativeName
                class Base {
                    @set:NativeName("SetHealth")
                    var health: Int = 100
                }
                """.trimIndent()
            )
        }
        
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import lua.Base
                fun test(b: Base) {
                    b.health = 200
                }
                """.trimIndent()
            )
        }
        
        val lua = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile, dependencyFile)
        )
        
        assertContains(lua, """
            ktox_require("lua/Base")
            
            ---@param b Base
            function test(b)
                b:SetHealth(200)
            end
        """.trimIndent())
    }

    @Test
    fun `NativeName on function call from dependency uses native name`() {
        val dependencyFile = File(tempDir, "HeroLib.kt").apply {
            writeText(
                """
                package game
                import com.isycat.ktox.annotations.NativeName
                interface CScriptHeroList {
                    @NativeName("GetHero")
                    fun getHero(nth: Int): String?
                }
                """.trimIndent()
            )
        }

        val sourceFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                import game.CScriptHeroList
                fun useHeroList(heroList: CScriptHeroList) {
                    val hero = heroList.getHero(0)
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile, dependencyFile)
        )

        assertContains(lua, "heroList:GetHero(0)")
        assertFalse(lua.contains("heroList:getHero(0)"))
    }

    @Test
    fun `NativeName on function call via imported top-level val uses native name`() {
        val dependencyFile = File(tempDir, "HeroLib.kt").apply {
            writeText(
                """
                package game
                import com.isycat.ktox.annotations.NativeName
                interface CScriptHeroList {
                    @NativeName("GetHero")
                    fun getHero(nth: Int): String?
                }
                val HeroList: CScriptHeroList = TODO()
                """.trimIndent()
            )
        }

        val sourceFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                import game.HeroList
                fun main() {
                    val hero = HeroList.getHero(0)
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile, dependencyFile)
        )

        assertContains(lua, "HeroList:GetHero(0)")
        assertFalse(lua.contains("HeroList:getHero(0)"))
    }

    @Test
    fun `NativeName on classpath dependency class property uses native name`() {
        // lua.Base is a compiled class on the test classpath (not a source file).
        // This test verifies that @get:NativeName / @set:NativeName are resolved via
        // classpath reflection rather than PSI, matching real Gradle dependency usage.
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import lua.Base
                
                fun test(b: Base) {
                    val h = b.health
                    b.health = 200
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile),
        )

        assertContains(lua, "b:GetHealth()")
        assertFalse(lua.contains("b.health"))
        assertContains(lua, "b:SetHealth(200)")
    }

    @Test
    fun `NativeName on classpath dependency interface method uses native name`() {
        // game.CScriptHeroList is a compiled interface on the test classpath (not a source file).
        // This test verifies that @NativeName on interface methods is resolved via
        // classpath reflection rather than PSI, matching real Gradle dependency usage.
        val sourceFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                import game.CScriptHeroList
                fun useHeroList(heroList: CScriptHeroList) {
                    val hero = heroList.getHero(0)
                    val p1 = hero.potato
                    val p2 = hero.potato2
                    hero.potato2 = "potato2"
                    val p3 = hero.potato3
                    hero.potato3 = "potato3"
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile),
        )

        assertContains(lua, """
            ktox_require("game/CScriptHeroList")

            ---@param heroList CScriptHeroList
            function useHeroList(heroList)
                local hero = heroList:GetHero(0)
                local p1 = hero:GetPotato()
                local p2 = hero:GetPotato2()
                hero:SetPotato2("potato2")
                local p3 = hero.potato3
                hero.potato3 = "potato3"
            end
        """.trimIndent())

        assertContains(lua, "heroList:GetHero(0)")
        assertFalse(lua.contains("heroList:getHero(0)"))
    }

    @Test
    fun `NativeName NORMAL on classpath dependency class uses native name for member access`() {
        // lua.Baker is a compiled class with @NativeName("LuaBaker", TranspileBehavior.NORMAL)
        // and property accessors @get:NativeName("GetBread") / @set:NativeName("SetBread").
        // Verifies that the reflection-based reader correctly reads @NativeName from compiled
        // annotations that carry a non-default `transpileBehavior` — the "across JARs" path
        // handles TranspileBehavior.NORMAL the same way as TranspileBehavior.NONE (default).
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import lua.Baker

                fun useBaker(b: Baker) {
                    val x = b.bread
                    b.bread = "rye"
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile),
        )

        assertContains(lua, "b:GetBread()")
        assertFalse(lua.contains("b.bread"))
        assertContains(lua, "b:SetBread(\"rye\")")
    }

    @Test
    fun `NativeName NORMAL on classpath top-level function uses native name at call sites`() {
        // game.NormalNativeFn is a compiled top-level function with
        // @NativeName("NormalNativeFn", TranspileBehavior.NORMAL).
        // Verifies that reflection-based call-site resolution uses "NormalNativeFn" even
        // when the compiled annotation carries a non-default `transpileBehavior` field.
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import game.normalNativeFn

                fun test() {
                    val result = normalNativeFn(42)
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile),
        )

        assertContains(lua, "NormalNativeFn(42)")
        assertFalse(lua.contains("normalNativeFn(42)"), "Kotlin name must not appear in output")
    }

    @Test
    fun `NativeName on interface declaration uses native name`() {
        // A source file declares @NativeName("PoTayToe", NORMAL) interface Potato.
        // The transpiled Lua output must use PoTayToe (not Potato) as the interface name.
        val interfaceFile = File(tempDir, "Potato.kt").apply {
            writeText(
                """
                package food
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.TranspileBehavior

                @NativeName("PoTayToe", TranspileBehavior.NORMAL)
                interface Potato {
                    fun eat(): String
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(
            interfaceFile,
            allSourceFiles = listOf(interfaceFile),
        )

        assertContains(lua, "-- Interface: PoTayToe")
        assertContains(lua, "PoTayToe = {}")
        assertContains(lua, "PoTayToe.__index = PoTayToe")
        assertContains(lua, "function PoTayToe:eat() end")
        assertFalse(lua.contains("local Potato"))
        assertFalse(lua.contains("-- Interface: Potato"))
    }

    @Test
    fun `NativeName on class declaration uses native name`() {
        // A source file declares @NativeName("PoTayToe", NORMAL) class Potato.
        // The transpiled Lua output must use PoTayToe (not Potato) as the class name.
        val classFile = File(tempDir, "Potato.kt").apply {
            writeText(
                """
                package food
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.TranspileBehavior

                @NativeName("PoTayToe", TranspileBehavior.NORMAL)
                class Potato {
                    fun eat(): String = "yum"
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(
            classFile,
            allSourceFiles = listOf(classFile),
        )

        assertContains(lua, "PoTayToe = {}")
        assertContains(lua, "PoTayToe.__index = PoTayToe")
        assertContains(lua, "function PoTayToe:new()")
        assertContains(lua, "function PoTayToe:eat()")
        assertFalse(lua.contains("Potato = {}"))
        assertFalse(lua.contains("Potato.__index"))
    }

    // -------------------------------------------------------------------------
    // Compound assignment (+=, -=, …) on properties with function accessors
    // -------------------------------------------------------------------------

    @Test
    fun `compound assign on classpath dependency property with NativeName uses setter`() {
        // lua.Base has @get:NativeName("GetHealth") / @set:NativeName("SetHealth") on `health`.
        // hero.health += 25  must become  hero:SetHealth(hero:GetHealth() + 25)
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import lua.Base

                fun test(b: Base) {
                    b.health += 25
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))

        assertContains(lua, "b:SetHealth(ktox_wrap32(b:GetHealth() + 25))")
        assertFalse(lua.contains("b.health"), "direct field access must not appear")
        assertFalse(lua.contains("b:GetHealth() ="), "getter result must not be an assignment target")
    }

    @Test
    fun `compound assign on source-file property with NativeName uses setter`() {
        // Verify the same behaviour when the class is defined in a source file (PSI path).
        val defFile = File(tempDir, "Entity.kt").apply {
            writeText(
                """
                import com.isycat.ktox.annotations.NativeName

                class Entity {
                    @get:NativeName("GetMana")
                    @set:NativeName("SetMana")
                    var mana: Int = 0
                }
                """.trimIndent()
            )
        }
        val callFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                fun use(e: Entity) {
                    e.mana += 50
                    e.mana -= 10
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(callFile, allSourceFiles = listOf(defFile, callFile))

        assertContains(lua, "e:SetMana(ktox_wrap32(e:GetMana() + 50))")
        assertContains(lua, "e:SetMana(ktox_wrap32(e:GetMana() - 10))")
        assertFalse(lua.contains("e.mana"), "direct field access must not appear")
    }

    @Test
    fun `NativeName resolved for inferred-type local from classpath method return`() {
        // game.CScriptHeroList.getHero() returns CScriptHeroList.
        // hero's type must be inferred from the return type so that subsequent
        // property accesses on hero resolve @NativeName via classpath reflection.
        val sourceFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                import game.CScriptHeroList

                fun test(heroList: CScriptHeroList) {
                    val hero = heroList.getHero(0)
                    val p2 = hero.potato2
                    hero.potato2 = "x"
                    hero.potato2 += "y"
                }
                """.trimIndent()
            )
        }

        val lua = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))

        // getter
        assertContains(lua, "hero:GetPotato2()")
        // plain setter
        assertContains(lua, "hero:SetPotato2(\"x\")")
        // compound-assign setter: string += → uses .. for Lua string concatenation
        assertContains(lua, "hero:SetPotato2(hero:GetPotato2() .. \"y\")")
        // raw field access must not appear
        assertFalse(lua.contains("hero.potato2"), "direct field access must not appear")
        assertFalse(lua.contains("hero:GetPotato2() ="), "getter result must not be an assignment target")
    }

    // -------------------------------------------------------------------------
    // Symbol-index exemption from skip-package filtering
    // -------------------------------------------------------------------------

    @Test
    fun `symbol-indexed import from a skip package still emits a require`() {
        // Simulates a ktox-dota-lib function (e.g. onGameEvent) whose FQN starts with
        // "com.isycat.ktox." — normally suppressed by the default skip list — but whose
        // real Lua output file is registered in the symbol index.
        val testFile = File(tempDir, "Test.kt")
        val symbolIndex = mapOf(
            "com.isycat.ktox.dota.lib.onGameEvent" to "com/isycat/ktox/dota/lib/OnGameEvent",
        )
        val lua = transpiler.transpile(
            testFile.apply {
                writeText(
                    """
                    import com.isycat.ktox.dota.lib.onGameEvent
                    fun doThing() {}
                    """.trimIndent()
                )
            },
            skipRequirePackages = setOf("com.isycat.ktox."),
            symbolIndex = symbolIndex,
            allSourceFiles = listOf(testFile),
        )
        assertContains(
            lua,
            """ktox_require("com/isycat/ktox/dota/lib/OnGameEvent")""",
        )
    }

    @Test
    fun `non-indexed import from skip package is still suppressed`() {
        // Annotation-only class in com.isycat.ktox.* has no Lua output and must NOT
        // produce a require(), even though the package prefix is the same as above.
        val testFile = File(tempDir, "Test.kt")
        val lua = transpiler.transpile(
            testFile.apply {
                writeText(
                    """
                    import com.isycat.ktox.dota.Dota2Class
                    fun doThing() {}
                    """.trimIndent()
                )
            },
            skipRequirePackages = setOf("com.isycat.ktox."),
            symbolIndex = emptyMap(),
            allSourceFiles = listOf(testFile),
        )
        assertFalse(
            lua.contains("""ktox_require("com/isycat/ktox/dota/Dota2Class")"""),
            "annotation-only import must not emit a require",
        )
    }

    @Test
    fun `user skip packages are not lost alongside dota plugin skip packages`() {
        // Simulates the DotaAddonPlugin merging "com.isycat.ktox." into an existing
        // user-configured set that already contains "com.isycat.dota.lua".
        // Both entries must remain active in the final skip list.
        val testFile = File(tempDir, "Test.kt")
        val lua = transpiler.transpile(
            testFile.apply {
                writeText(
                    """
                    import com.isycat.dota.lua.CustomUI
                    import com.isycat.ktox.dota.Dota2Class
                    fun doThing() {}
                    """.trimIndent()
                )
            },
            skipRequirePackages = setOf("com.isycat.dota.lua", "com.isycat.ktox."),
            symbolIndex = emptyMap(),
            allSourceFiles = listOf(testFile),
        )
        assertFalse(
            lua.contains("""ktox_require("com/isycat/dota/lua/CustomUI")"""),
            "user-configured skip package must suppress the dota.lua require",
        )
        assertFalse(
            lua.contains("""ktox_require("com/isycat/ktox/dota/Dota2Class")"""),
            "dota-plugin skip package must suppress the Dota2Class require",
        )
    }

    // -------------------------------------------------------------------------
    // Deployed-output runtime-lib detection (bug #3): runtime libs required by
    // library `.lua` extracted from dependency JARs (or other transpiled output)
    // must be deployed even when the current module's Kotlin sources don't use them.
    // -------------------------------------------------------------------------

    @Test
    fun `detectDeployedRuntimeLibs finds runtime libs required by deployed lua output`() {
        // Simulate deployed output (e.g. extracted from a :shared dependency JAR) that
        // requires a runtime lib the current module's own sources never reference.
        File(tempDir, "shared.lua").writeText(
            """
            require("ktox-lib")
            ktox_require("ktox_sequence")
            ktox_require("features/Shared")
            """.trimIndent(),
        )
        val found = KotlinToLuaTranspiler.detectDeployedRuntimeLibs(tempDir)
        assertContains(found, "ktox_sequence")
        assertFalse(
            found.contains("features/Shared"),
            "project require paths must not be mistaken for runtime libs",
        )
    }
}
