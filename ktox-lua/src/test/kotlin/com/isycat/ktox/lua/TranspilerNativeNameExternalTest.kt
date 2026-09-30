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
    fun `source-defined NativeName overloads resolve by argument type`() {
        // Two source-defined @NativeName functions sharing a name, distinguished by arg type: the call site
        // must pick the overload matching its arguments (the source analog of classpath overload resolution).
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName
                @NativeName("AddByName") external fun addThing(name: String)
                @NativeName("AddByCount") external fun addThing(count: Int)
                fun defaultScript() {
                    addThing("x")
                    addThing(5)
                }
                """.trimIndent(),
            )
        assertContains(lua, "AddByName(\"x\")")
        assertContains(lua, "AddByCount(5)")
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
    fun `string template with a String member emits no redundant tostring`() {
        val lua =
            transpileSource(
                """
                object Game {
                    var label = ""
                    fun announce() {
                        println("${'$'}label done")
                    }
                }
                """.trimIndent(),
            )
        // `label` is a String member, so Lua `..` concatenates it directly — no ktox_tostring() wrapper.
        assertContains(lua, "Game.label .. \" done\"")
        assertFalse(lua.contains("ktox_tostring(Game.label)"), "String member must not be wrapped in tostring:\n$lua")
    }

    @Test
    fun `bare call to an inherited NativeName member method is qualified with self`() {
        val lua =
            transpileSource(
                """
                class MyAbility : AbilityFixture {
                    fun use() {
                        val r = getSpecialValueFor("radius")
                    }
                }
                """.trimIndent(),
            )
        // The unqualified call targets the implicit receiver — must be `self:GetSpecialValueFor(...)`,
        // not a bare global `GetSpecialValueFor(...)` (nil at runtime).
        assertTrue(
            lua.contains("self:GetSpecialValueFor(\"radius\")"),
            "inherited member call must be qualified with self:, but found:\n$lua",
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
            lua.contains("b:SetHealth(ktox_wrap32(b:GetHealth() + 25))"),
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
            lua.contains("b:SetHealth(ktox_wrap32(b:GetHealth() - 5))"),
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
                return ktox_filter(ktox_filter(ktox_filter(ktox_map(ktox_filter(ktox_map(ktox_map(ktox_filter((ktox_range(0, PlayerResource:GetPlayerCount())), function(it)
                    return (PlayerResource:IsValidPlayer(it))
                end), function(it)
                    return it
                end), function(it)
                    return (PlayerResource:GetPlayer(it))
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
                local __ok, __r = pcall(function()
                    CustomUI:DynamicHudCreate(1, "", "", "")
                end)
                local __handled = true
                if not __ok then
                    if ktox_exception_matches(__r, "Exception") then
                        local e = ktox_exception_wrap(__r)
                        println("Failed to create dynamic HUD. Expected! bs params")
                    else
                        __handled = false
                    end
                end
                if not __ok and not __handled then
                    error(__r, 0)
                end
                local hero = HeroList:GetHero(0)
                if hero ~= nil then
                    Msg("First hero found: " .. hero:GetUnitName())
                    local hp = hero:GetHealth()
                    hero:SetHealth(ktox_wrap32(hero:GetHealth() + 25))
                    Msg("Hero health is now " .. ktox_tostring(hp))
                end
                ListenToGameEvent("player_chat", function(event)
                    local zxc = event
                    println("Player " .. ktox_tostring(event.playerid) .. " said: " .. event.text)
                    println("HELLO:) " .. #(getActivePlayers()))
                    return ktox_forEach(ktox_map(ktox_filter(ktox_map(ktox_map(ktox_filter((ktox_range(0, PlayerResource:GetPlayerCount())), function(it)
                        return (PlayerResource:IsValidPlayer(it))
                    end), function(it)
                        return it
                    end), function(it)
                        return (PlayerResource:GetPlayer(it))
                    end), function(it)
                        return it ~= nil
                    end), function(it)
                        return it
                    end), function(it)
                        println("alive: " .. ktox_tostring(it:IsAlive()))
                        println("hero: " .. it:GetAssignedHero():GetUnitName())
                        println("heroAlive: " .. ktox_tostring(it:GetAssignedHero():IsAlive()))
                        println("isPlayer: " .. ktox_tostring(it:IsPlayer()))
                        return println("team: " .. ktox_tostring(it:GetTeam()))
                    end)
                end, nil)
            end


            -- Auto-generated call to main function
            main()
        """.trimIndent())
    }

    @Test
    fun `enum constant access lowers to the bare NativeName global`() {
        // A classpath enum constant (Dota-style) must lower to its @NativeName global, with
        // no enum-type receiver and no accessor call: TestTeam.BAD -> TEAM_BAD.
        val lua = transpileSource(
            """
            fun pick(): Int {
                val t = TestTeam.BAD
                return t.v
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("local t = TEAM_BAD"), "enum constant should be the bare global, got:\n$lua")
        assertFalse(lua.contains("TestTeam:TEAM_BAD()"), "must not emit an accessor call, got:\n$lua")
        assertFalse(lua.contains("TestTeam.BAD"), "must not keep the enum-type receiver, got:\n$lua")
    }

    @Test
    fun `enum constant passed as an argument lowers to the bare NativeName global`() {
        val lua = transpileSource(
            """
            fun spawn() {
                createThing(TestTeam.GOOD)
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("createThing(TEAM_GOOD)"), "enum arg should be the bare global, got:\n$lua")
        assertFalse(lua.contains("TestTeam"), "must not reference the enum type, got:\n$lua")
    }

    @Test
    fun `enum constant without an entry NativeName still lowers to the bare global`() {
        // TestTeam.PLAIN has no entry-level @NativeName, but the enum TYPE is @NativeName'd, so
        // its constant is a bare global (PLAIN), not the nil-indexing TestTeam.PLAIN.
        val lua = transpileSource(
            """
            fun spawn() {
                createThing(TestTeam.PLAIN)
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("createThing(PLAIN)"), "entry without @NativeName should be bare global, got:\n$lua")
        assertFalse(lua.contains("TestTeam.PLAIN"), "must not index the enum-type table, got:\n$lua")
    }

    @Test
    fun `operator plus on a classpath type lowers to the Lua operator`() {
        // A Lua __add metamethod is modelled as Kotlin `operator fun plus`, so `a + b` must
        // transpile to Lua `a + b` (which dispatches to __add), never `a:plus(b)`.
        val lua = transpileSource(
            """
            fun test(a: Vec, b: Vec) {
                val c = a + b
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("local c = a + b"), "operator plus should lower to +, got:\n$lua")
        assertFalse(lua.contains(":plus("), "must not emit a :plus() call, got:\n$lua")
    }

    @Test
    fun `NativeName metamethod method call renders as the Lua operator`() {
        // A call whose @NativeName is a Lua metamethod must render as the operator, never as a
        // `:__eq()` / `:__len()` method call: __eq → ==, __len → #.
        val lua = transpileSource(
            """
            fun test(a: Vec, b: Vec) {
                val e = a.eq(b)
                val l = a.len()
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("local e = (a == b)"), "__eq should render as ==, got:\n$lua")
        assertTrue(lua.contains("local l = (#a)"), "__len should render as #, got:\n$lua")
        assertFalse(lua.contains(":__eq"), "must not call __eq as a method, got:\n$lua")
        assertFalse(lua.contains(":__len"), "must not call __len as a method, got:\n$lua")
        assertFalse(lua.contains(":eq("), "must not use the raw Kotlin name 'eq', got:\n$lua")
    }

    @Test
    fun `NativeName getter resolves on a receiver whose type is inferred from a property read`() {
        // `val center = e.origin` (a property read) must infer center's type (Vec) from the
        // getter's return type, so a @get:NativeName member access on it resolves.
        val lua = transpileSource(
            """
            fun test(e: HasOrigin) {
                val center = e.origin
                val len = center.length
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("local center = e:GetOrigin()"), "origin getter should resolve, got:\n$lua")
        assertTrue(lua.contains("center:Length()"), "length getter via inferred type should resolve, got:\n$lua")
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
    fun `bare NativeName property assigns as a field while set-NativeName property calls the setter`() {
        // `label` has a bare @NativeName (a plain rename) → field assignment; `tag` has @set:NativeName
        // (a real setter method) → a setter call. A classpath property must distinguish the two.
        val lua = transpileSource(
            """
            fun test(p: PlayerController) {
                p.label = "hi"
                p.tag = "x"
            }
            """.trimIndent(),
        )
        assertContains(lua, "p.label = ")
        assertFalse(lua.contains("p:label("), "bare @NativeName var must assign, not call:\n$lua")
        assertContains(lua, "p:SetTag(")
    }

    @Test
    fun `KClass simpleName lowers to the injected class-name field`() {
        // Lets a function body turn a class parameter into its registered name — e.g. a ktox-dota-lib
        // overload `fun BaseNPC.addNewModifier(..., modifier: KClass<…>, …) = addNewModifier(...,
        // modifier.simpleName, ...)`. The field is written by class transpilers that opt in (@Dota2Class).
        val lua =
            transpileSource(
                """
                import kotlin.reflect.KClass
                fun test(c: KClass<*>) {
                    val n = c.simpleName
                }
                """.trimIndent(),
            )
        assertContains(lua, "local n = c.__ktox_class_name")
    }

    @Test
    fun `class literal argument to a source KClass extension keeps the class reference`() {
        // The #231 lowering (a `::class` literal to a NATIVE member's declared KClass param becomes
        // the simple-name string) must NOT hijack the library-extension pattern: an extension taking
        // KClass receives the class TABLE and reads `.simpleName` (`__ktox_class_name`) at runtime.
        val lua =
            transpileSource(
                """
                import kotlin.reflect.KClass
                class Marker
                fun PlayerController.snap(view: KClass<*>): Boolean = true
                fun test(p: PlayerController) {
                    p.snap(Marker::class)
                }
                """.trimIndent(),
            )
        assertContains(lua, "p:snap(Marker)")
        assertFalse(
            lua.contains("p:snap(\"Marker\")"),
            "extension KClass params must keep the class reference, got:\n$lua",
        )
    }

    @Test
    fun `source extension overloads a same-named member binding by argument type`() {
        // PlayerController has a String member `ping` (@NativeName PingName). A source EXTENSION
        // `ping(PlayerController)` overloads it: `p.ping("x")` must pick the member (p:PingName), and
        // `p.ping(q)` the extension (p:ping) — resolved by argument type, no separate name needed. This is
        // the mechanism behind ktox-dota-lib class-typed overloads (e.g. addNewModifier(KClass)).
        val lua =
            transpileSource(
                """
                fun PlayerController.ping(other: PlayerController) {}
                fun test(p: PlayerController, q: PlayerController) {
                    p.ping("x")
                    p.ping(q)
                }
                """.trimIndent(),
            )
        assertContains(lua, "p:PingName(\"x\")")
        assertContains(lua, "p:ping(q)")
    }

    @Test
    fun `overloaded classpath method resolves by argument signature`() {
        // `addThing(String)` → AddByName; `addThing(PlayerController)` → AddByController. The transpiler
        // must pick the overload matching each argument's type, not merely the first method by name.
        val lua =
            transpileSource(
                """
                fun test(p: PlayerController, q: PlayerController) {
                    p.addThing("hi")
                    p.addThing(q)
                }
                """.trimIndent(),
            )
        assertContains(lua, "p:AddByName(")
        assertContains(lua, "p:AddByController(")
    }

    @Test
    fun `class literal lowers to the class reference`() {
        // ktox has no runtime KClass; `Foo::class` is just the class reference (its global table).
        val lua =
            transpileSource(
                """
                class Foo
                fun pick(): Any = Foo::class
                """.trimIndent(),
            )
        assertContains(lua, "return Foo")
        assertFalse(lua.contains("::class"), "class literal must be lowered, got:\n$lua")
    }

    @Test
    fun `set-NativeName resolves on a local inferred from a top-level call result`() {
        // `c`'s type is inferred from the receiver-less call `spawnController()` (return type
        // PlayerController), so `c.tag = …` must resolve to the SetTag setter — not a no-op field write.
        val lua =
            transpileSource(
                """
                fun test() {
                    val c = spawnController()
                    c.tag = "x"
                }
                """.trimIndent(),
            )
        assertContains(lua, "c:SetTag(")
        assertFalse(lua.contains("c.tag ="), "setter on a call-inferred local must call SetTag, got:\n$lua")
    }

    @Test
    fun `set-NativeName resolves directly on a top-level call result`() {
        // The receiver of `.tag` is the call result `spawnController()` itself (no intermediate local);
        // its type must still resolve so the assignment lowers to a SetTag call.
        val lua =
            transpileSource(
                """
                fun test() {
                    spawnController().tag = "x"
                }
                """.trimIndent(),
            )
        assertContains(lua, ":SetTag(")
        assertFalse(lua.contains(".tag ="), "setter on a call result must call SetTag, got:\n$lua")
    }

    @Test
    fun `NativeName getter returning a value class (name-mangled) resolves`() {
        // `playerID`'s getter returns the PlayerID value class, so its JVM name is mangled
        // (getPlayerID-<hash>). The classpath @NativeName resolution must match the mangled getter, not
        // just the exact name, or it falls back to a bare (undefined) field access.
        val lua = transpileSource(
            """
            fun test(p: PlayerController) {
                val id = p.playerID
            }
            """.trimIndent(),
        )
        assertContains(lua, "p:GetPlayerID()")
        assertFalse(lua.contains("p.playerID"), "value-class getter must resolve @NativeName, got:\n$lua")
    }

    @Test
    fun `value-class dot-value lowers to identity through a bare-name alias local`() {
        // `current` is a bare-name alias of the nullable value-class parameter `item`; its type must be
        // inferred from `item` so `current.value` lowers to identity (the wrapper is erased at runtime),
        // not a literal `current.value` field access. PlayerID is a @JvmInline value class fixture.
        val lua = transpileSource(
            """
            fun test(item: PlayerID?) {
                val current = item
                if (current != null) {
                    val v = current.value
                }
            }
            """.trimIndent(),
        )
        assertContains(lua, "local v = current")
        assertFalse(lua.contains("current.value"), "value-class .value must lower to identity, got:\n$lua")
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
        // Since #226 the `!!` is a throwing check rather than an erasure; the native name still
        // resolves through the wrapped receiver.
        assertTrue(
            lua.contains("ktox_notNull(player0):GetTeam()"),
            "Should resolve GetTeam() through the throwing !! receiver, got:\n$lua",
        )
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
        //
        // The two `it`-rooted statements are DELIBERATELY invalid Kotlin — nothing binds `it` there
        // — so those receivers have no type at all. They used to rename anyway, via a last-resort
        // scan that matched the member name against every explicit import of the file. That scan is
        // gone (#180): it is unsound (an unrelated imported type must not lend a rename) and it made
        // emitted output depend on which imports a file happens to carry, so deleting an unused
        // import silently changed a call's name. Only genuinely typed receivers rename now.
        //
        // The two typed lets are the ifs core makes of a statement-level safe let (inlineSafeScopeCalls); the
        // `it`-rooted let keeps its lambda, since the frontend can place none of the body's `it` reads.
        val expected =
            """
            function meta(metaAf)
                println(metaAf.parent.parent.parent.potato)
                local __held0 = metaAf.parent
                if __held0 ~= nil then
                    local __held1 = __held0.parent
                    if __held1 ~= nil then
                        println(__held1.parent.parent.potato)
                    end
                end
                println(it.parentN)
                ktox_safe_call(it.parent, function(it)
                    return println(it.parent:getParentM().parent.parentN:getPotatoM())
                end)
            end
            """.trimIndent()

        assertTrue(
            lua.contains(expected),
            "Typed receivers must rename and untypeable ones must not, but found:\n$lua",
        )
    }
}
