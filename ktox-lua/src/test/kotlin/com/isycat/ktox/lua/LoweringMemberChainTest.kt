package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Regressions for the PSI lowering pass: resolution that depends on ALREADY-REWRITTEN parts of the tree
 * must keep working (the lowering stamps source names as userData for exactly this).
 */
class LoweringMemberChainTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-lowering-chain-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `member collection forEach resolves the element's @NativeName method`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    object Controller {
                        private val spawned = mutableListOf<BaseNPC>()

                        fun clear() {
                            spawned.forEach { if (!it.isNull) it.removeSelf() }
                        }
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("it:RemoveSelf()"), "element @NativeName method must resolve:\n$lua")
        assertTrue(lua.contains("it:IsNull()"), "element @NativeName property must resolve:\n$lua")
    }

    @Test
    fun `a local typed by a renamed initializer call still resolves member natives inside a lambda`() {
        // Mirrors the example's upgrade listener: inside a callback lambda, a local is typed from a
        // classpath call the LOWERING has already renamed (GetPlayer); its members must still resolve.
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    object Controller {
                        fun register(cb: (Int) -> Unit) {}

                        fun start() {
                            register { slot ->
                                val player = PlayerResource.getPlayer(PlayerID(slot))
                                if (player != null && player.isAlive) {
                                    val hero = player.assignedHero
                                    hero.removeSelf()
                                }
                            }
                        }
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains(":GetPlayer("), "initializer call must be renamed:\n$lua")
        assertTrue(lua.contains("player:IsAlive()"), "typed-local property must resolve:\n$lua")
        assertTrue(lua.contains("player:GetAssignedHero()"), "typed-local getter must resolve:\n$lua")
        assertTrue(lua.contains("hero:RemoveSelf()"), "chained-local method must resolve:\n$lua")
    }
}
