package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerControlFlowTest {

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
}
