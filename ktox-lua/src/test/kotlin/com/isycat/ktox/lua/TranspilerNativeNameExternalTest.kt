package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertContains
import kotlin.test.assertTrue

class TranspilerNativeNameExternalTest {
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

    @Test
    fun `NativeName NONE on top-level external function suppresses declaration`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName
                @NativeName("Msg")
                external fun msg(message: String)
                """.trimIndent(),
            )

        assertFalse(
            lua.contains("function Msg"),
            "NONE: external function declaration must be suppressed, but found:\n$lua",
        )
        assertFalse(
            lua.contains("function msg"),
            "NONE: external function declaration must be suppressed, but found:\n$lua",
        )
    }

    @Test
    fun `NativeName NORMAL on top-level external function emits declaration with native name`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.TranspileBehavior
                @NativeName("Msg", TranspileBehavior.NORMAL)
                external fun msg(message: String)
                """.trimIndent(),
            )

        assertTrue(
            lua.contains("function Msg(message) end"),
            "NORMAL: should contain function Msg declaration, but found:\n$lua",
        )
    }

    @Test
    fun `NativeName on call to top-level external function uses native name`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName
                @NativeName("Msg")
                external fun msg(message: String)
                
                fun test() {
                    msg("hello")
                }
                """.trimIndent(),
            )

        val expected =
            """
            function test()
                Msg("hello")
            end
            """.trimIndent()

        assertTrue(
            lua.contains(expected),
            "Should contain Msg(\"hello\") call with proper indentation, but found:\n$lua",
        )
    }

    @Test
    fun `NativeName on call to top-level function from classpath uses native name`() {
        // Mocking the behavior of having game.nessage in a game.NessageFunctionKt class
        val lua =
            transpileSource(
                """
                import game.nessage
                    
                fun main() {
                    nessage("hello")
                }
                """.trimIndent(),
            )

        val expected =
            """
            local function main()
                Nessage("hello")
            end
            """.trimIndent()

        assertTrue(
            lua.contains(expected),
            "Should contain Nessage(\"hello\") call with proper indentation, but found:\n$lua",
        )
    }

    @Test
    fun `NativeName on call to top-level function via star import`() {
        val lua =
            transpileSource(
                """
                import game.*
                    
                fun main() {
                    nessage("hello")
                }
                """.trimIndent(),
            )

        val expected =
            """
            local function main()
                Nessage("hello")
            end
            """.trimIndent()

        assertTrue(
            lua.contains(expected),
            "Should contain Nessage(\"hello\") via star import, but found:\n$lua",
        )
    }


    @Test
    fun `NativeName on property call from classpath uses native name`() {
        val lua =
            transpileSource(
                """
                import game.CScriptHeroList
                    
                fun main() {
                    CScriptHeroList.getHero(0)
                }
                """.trimIndent(),
            )

        val expected =
            """
            local function main()
                CScriptHeroList:GetHero(0)
            end
            """.trimIndent()

        assertTrue(
            lua.contains(expected),
            "Should contain CScriptHeroList:GetHero(0) call with proper indentation, but found:\n$lua",
        )
    }

    @Test
    fun `NativeName get on classpath property uses getter function`() {
        val lua = transpileSource(
            """
            import lua.Base
            fun test(b: Base) {
                val h = b.health
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("b:GetHealth()"), "Should call GetHealth() getter, got:\n$lua")
        assertFalse(lua.contains("b.health"), "Should not access field directly, got:\n$lua")
    }

    @Test
    fun `NativeName set on classpath property uses setter function`() {
        val lua = transpileSource(
            """
            import lua.Base
            fun test(b: Base) {
                b.health = 200
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("b:SetHealth(200)"), "Should call SetHealth(200) setter, got:\n$lua")
        assertFalse(lua.contains("b.health"), "Should not assign field directly, got:\n$lua")
    }

    @Test
    fun `NativeName compound plusAssign on classpath property uses getter and setter`() {
        val lua = transpileSource(
            """
            import lua.Base
            fun test(b: Base) {
                b.health += 25
            }
            """.trimIndent(),
        )
        assertTrue(
            lua.contains("b:SetHealth(b:GetHealth() + 25)"),
            "Should emit SetHealth(GetHealth() + 25), got:\n$lua",
        )
        assertFalse(lua.contains("ktox_plusAssign"), "Should not use ktox_plusAssign, got:\n$lua")
    }

    @Test
    fun `NativeName compound minusAssign on classpath property uses getter and setter`() {
        val lua = transpileSource(
            """
            import lua.Base
            fun test(b: Base) {
                b.health -= 5
            }
            """.trimIndent(),
        )
        assertTrue(
            lua.contains("b:SetHealth(b:GetHealth() - 5)"),
            "Should emit SetHealth(GetHealth() - 5), got:\n$lua",
        )
    }

    @Test
    fun `NativeName on classpath property get-only uses getter function`() {
        val lua = transpileSource(
            """
            import game.CScriptHeroList
            fun test(h: CScriptHeroList) {
                val p = h.potato
                val p2 = h.potato2
                h.potato2 = "new"
                val p3 = h.potato3
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("h:GetPotato()"), "Should call GetPotato(), got:\n$lua")
        assertTrue(lua.contains("h:GetPotato2()"), "Should call GetPotato2(), got:\n$lua")
        assertTrue(lua.contains("h:SetPotato2(\"new\")"), "Should call SetPotato2(), got:\n$lua")
        assertTrue(lua.contains("h.potato3"), "potato3 has no NativeName, should be field access, got:\n$lua")
    }

    @Test
    fun `NativeName on explicit lambda parameter property uses native name`() {
        val lua = transpileSource(
            """
            import lua.Base
            fun test(items: List<Base>) {
                items.forEach { b: Base ->
                    val h = b.health
                }
            }
            """.trimIndent(),
        )
        assertTrue(
            lua.contains("b:GetHealth()"),
            "Should call GetHealth() inside lambda with typed param, got:\n$lua",
        )
    }

    @Test
    fun `NativeName on nested property access via dot is correctly resolved`() {
        val kotlin = """
            fun getActivePlayers(): List<PlayerController> =
                (0..PlayerResource.playerCount)
                    .filter { PlayerResource.isValidPlayer(it) }
                    .map { PlayerID(it) }
                    .map { PlayerResource.getPlayer(it) }
                    .filter { it != null }
                    .map { it as PlayerController }
                    .filter { it.isPlayer }
                    .filter { it.isAlive }
                    .filter { it.assignedHero.isAlive }

            fun main() {
                msg("Hello from Kotlin Dota 2 Lua!")

                try {
                    CustomUI.dynamicHudCreate(PlayerID(1), "", "", "")
                } catch (e: Exception) {
                    println("Failed to create dynamic HUD. Expected! bs params")
                }

                val hero = HeroList.getHero(0)
                if (hero != null) {
                    msg("First hero found: ${'$'}{hero.unitName}")
                    val hp = hero.health
                    hero.health += 25
                    msg("Hero health is now ${'$'}hp")
                }

                listenToGameEvent(
                    "player_chat",
                    { event ->
                        val zxc = event as PlayerChat
                        println("Player ${'$'}{event.playerid} said: ${'$'}{event.text}")
                        println("HELLO:) " + getActivePlayers().size)
                        (0..PlayerResource.playerCount)
                            .filter { PlayerResource.isValidPlayer(it) }
                            .map { PlayerID(it) }
                            .map { PlayerResource.getPlayer(it) }
                            .filter { it != null }
                            .map { it as PlayerController }
                            .forEach {
                                println("alive: ${'$'}{it.isAlive}")
                                println("hero: ${'$'}{it.assignedHero.unitName}")
                                println("heroAlive: ${'$'}{it.assignedHero.isAlive}")
                                println("isPlayer: ${'$'}{it.isPlayer}")
                                println("team: ${'$'}{it.team}")
                            }
                    },
                    null,
                )
            }
        """.trimIndent()
        val lua = transpileSource(kotlin)
        println("Debug bad nativename ignoring")
        println(lua)
        assertContains(lua, """
            function getActivePlayers()
                return ktox_filter(ktox_filter(ktox_filter(ktox_map(ktox_filter(ktox_map(ktox_map(ktox_filter(({0, PlayerResource:GetPlayerCount()}), function(it)
                    return PlayerResource:IsValidPlayer(it)
                end), function(it)
                    return it
                end), function(it)
                    return PlayerResource:GetPlayer(it)
                end), function(it)
                    return it ~= nil
                end), function(it)
                    return it
                end), function(it)
                    return it:IsPlayer()
                end), function(it)
                    return it:IsAlive()
                end), function(it)
                    return it:GetAssignedHero():IsAlive()
                end)
            end

            local function main()
                Msg("Hello from Kotlin Dota 2 Lua!")
                local __ok, __err = pcall(function()
                    CustomUI:DynamicHudCreate(1, "", "", "")
                end)
                if not __ok then
                    local e = __err
                    println("Failed to create dynamic HUD. Expected! bs params")
                end
                local hero = HeroList:GetHero(0)
                if hero ~= nil then
                    Msg("First hero found: " .. tostring(hero:GetUnitName()))
                    local hp = hero:GetHealth()
                    hero:SetHealth(hero:GetHealth() + 25)
                    Msg("Hero health is now " .. tostring(hp))
                end
                ListenToGameEvent("player_chat", function(event)
                    local zxc = event
                    println("Player " .. tostring(event.playerid) .. " said: " .. tostring(event.text))
                    println("HELLO:) " .. #(getActivePlayers()))
                    return ktox_forEach(ktox_map(ktox_filter(ktox_map(ktox_map(ktox_filter(({0, PlayerResource:GetPlayerCount()}), function(it)
                        return PlayerResource:IsValidPlayer(it)
                    end), function(it)
                        return it
                    end), function(it)
                        return PlayerResource:GetPlayer(it)
                    end), function(it)
                        return it ~= nil
                    end), function(it)
                        return it
                    end), function(it)
                        println("alive: " .. tostring(it:IsAlive()))
                        println("hero: " .. tostring(it:GetAssignedHero():GetUnitName()))
                        println("heroAlive: " .. tostring(it:GetAssignedHero():IsAlive()))
                        println("isPlayer: " .. tostring(it:IsPlayer()))
                        return println("team: " .. tostring(it:GetTeam()))
                    end)
                end, nil)
            end


            -- Auto-generated call to main function
            main()
        """.trimIndent())
    }

    @Test
    fun `NativeName metamethod method call honours native name not the Kotlin name`() {
        // A method whose @NativeName is a Lua metamethod (Vec.add → "__add"): the call must
        // use the @NativeName ("__add"), never the raw Kotlin name ("add").
        val lua = transpileSource(
            """
            fun test(a: Vec, b: Vec) {
                val c = a.add(b)
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("local c = a:__add(b)"), "Should honour @NativeName(\"__add\"), got:\n$lua")
        assertFalse(lua.contains("a:add(b)"), "Must not emit the raw Kotlin name 'add', got:\n$lua")
    }

    @Test
    fun `NativeName metamethod call on receiver inferred from a property read`() {
        // Mirrors WaveDefense: `val center = hero.absOrigin` (a property read) feeds a
        // metamethod call `center.add(...)`.  The local's type must be inferred from the
        // property getter's return type (Vec) so the @NativeName("__add") resolves.
        val lua = transpileSource(
            """
            fun test(e: HasOrigin, other: Vec) {
                val center = e.origin
                val p = center.add(other)
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("local center = e:GetOrigin()"), "origin getter should resolve, got:\n$lua")
        assertTrue(lua.contains("center:__add(other)"), "metamethod @NativeName should resolve, got:\n$lua")
        assertFalse(lua.contains("center:add("), "Must not emit the raw Kotlin name 'add', got:\n$lua")
    }

    @Test
    fun `NativeName on property of inferred-type variable from bang-bang initializer`() {
        // player0's type is NOT explicitly annotated — it must be inferred from
        // PlayerResource.getPlayer(...)!! whose return type is PlayerController.
        val lua = transpileSource(
            """
            fun test(playerId: Int) {
                val player0 = PlayerResource.getPlayer(PlayerID(playerId))!!
                val p0Team = player0.team
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("player0:GetTeam()"), "Should resolve GetTeam() via inferred type, got:\n$lua")
        assertFalse(lua.contains("player0.team"), "Should not emit field access for team, got:\n$lua")
    }

    @Test
    fun `NativeName on property via bang-bang receiver uses native name`() {
        // player0 has explicit type PlayerController; the !! at the call site still needs
        // to not prevent NativeName resolution.
        val lua = transpileSource(
            """
            fun test(player0: PlayerController?) {
                val t = player0!!.team
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("player0:GetTeam()"), "Should resolve GetTeam() through !! receiver, got:\n$lua")
        assertFalse(lua.contains("player0.team"), "Should not emit field access for team, got:\n$lua")
    }

    @Test
    fun `NativeName on property via safe-call bang-bang receiver uses native name`() {
        // player0 has explicit type PlayerController?; player0?.team!! must still use GetTeam()
        val lua = transpileSource(
            """
            fun test(player0: PlayerController?) {
                val t = player0?.team!!
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains(":GetTeam()"), "Should resolve GetTeam() through ?.!! receiver, got:\n$lua")
    }

    @Test
    fun `plain constructor parameter is NOT confused with a same-named getter on an imported class`() {
        // Regression: `val hero: CScriptHeroList` (plain property, no @NativeName) was being
        // incorrectly treated as `GetHero()` because the last-resort import scan matched the
        // `getHero()` method on the imported CScriptHeroList class.  The bare name `hero` must
        // remain a plain field access (`self.hero`), not a function call (`self:GetHero()`).
        val lua = transpileSource(
            """
            import game.CScriptHeroList
            class HeroStats(val hero: CScriptHeroList) {
                fun getPotato(): String {
                    return hero.potato
                }
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            ---@class HeroStats
            ---@field hero CScriptHeroList
            HeroStats = {}
            HeroStats.__index = HeroStats

            function HeroStats:new(hero)
                local self = setmetatable({}, HeroStats)
                self.hero = hero
                return self
            end

            ---@return string
            function HeroStats:getPotato()
                return self.hero:GetPotato()
            end
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `plain constructor parameter of classpath type used bare in class body is plain field access`() {
        // A plain `val hero: Base` with no @NativeName must transpile bare `hero` inside the
        // class body to `self.hero` — not to `self:GetHero()` or any other function call.
        val lua = transpileSource(
            """
            import lua.Base
            class HeroStats(val hero: Base) {
                fun getHealth(): Int {
                    return hero.health
                }
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            ---@class HeroStats
            ---@field hero Base
            HeroStats = {}
            HeroStats.__index = HeroStats

            function HeroStats:new(hero)
                local self = setmetatable({}, HeroStats)
                self.hero = hero
                return self
            end

            ---@return number
            function HeroStats:getHealth()
                return self.hero:GetHealth()
            end
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `NativeName on property call from classpath uses native name but meta af`() {
        val lua =
            transpileSource(
                """
                import game.MetaAsFuck
                fun meta(metaAf: MetaAsFuck) {
                    println(metaAf.parent.parent.parent.potato))
                    metaAf.parent?.let {
                        it.parent?.let { it2 ->
                            println(it2.parent.parent.potato)
                        }
                    }
                    println(it.parentN)
                    it.parent?.let {
                        println(it.parent.getParentM().parent.parentN.getPotatoM())
                    }
                }
                """.trimIndent(),
            )

        println(lua)

        // potato and parent are real vals, getPotatoM and GetParentM are real methods,
        // parentN is a superficial val with a @NativeName getter named GIVEMEParntNativeOKAY
        // i.e. .parentN doesn't exist, nor does getParentN(); only GIVEMEParntNativeOKAY()
        val expected =
            """
            function meta(metaAf)
                println(metaAf.parent.parent.parent.potato)
                ktox_safe_call(metaAf.parent, function(it)
                    do
                        local __t0 = it.parent
                        local __t1 = (__t0 ~= nil) and ktox_let(__t0, function(it2)
                            return println(it2.parent.parent.potato)
                        end) or nil
                        return __t1
                    end
                end)
                println(it:GIVEMEParntNativeOKAY())
                ktox_safe_call(it.parent, function(it)
                    return println(it.parent:getParentM().parent:GIVEMEParntNativeOKAY():getPotatoM())
                end)
            end
            """.trimIndent()

        assertTrue(
            lua.contains(expected),
            "Should contain CScriptHeroList:GetHero(0) call with proper indentation, but found:\n$lua",
        )
    }
}
