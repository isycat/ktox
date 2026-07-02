package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The implicit `it` in a trailing collection lambda must carry the element type produced by the chain
 * that feeds it — so `(0 until n).mapNotNull { h.getAbilityByIndex(it) }.firstOrNull { it.isAlive }`
 * types the second `it` as the mapped element ([BaseNPC]) and resolves its `@NativeName` members
 * (`it.isAlive` → `it:IsAlive()`), instead of degrading to a bare field access. Without this the example
 * had to hand-roll a typed `for` loop.
 */
class LambdaChainItTypeTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-lambda-chain-test").toFile()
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
    fun `implicit it in firstOrNull after mapNotNull resolves the mapped element type`() {
        val lua =
            transpileSource(
                """
                fun pick(h: AbilityHolder): BaseNPC? =
                    (0 until h.abilityCount)
                        .mapNotNull { h.getAbilityByIndex(it) }
                        .firstOrNull { it.isAlive && it.health > 0 }
                """.trimIndent(),
            )
        assertTrue(lua.contains(":IsAlive()"), "it.isAlive must resolve to the @NativeName getter:\n$lua")
        assertTrue(lua.contains(":GetHealth()"), "it.health must resolve to the @NativeName getter:\n$lua")
        assertFalse(lua.contains(".isAlive"), "it.isAlive must not degrade to a bare field:\n$lua")
    }

    @Test
    fun `implicit it in forEach after a mapNotNull-filter chain resolves the element type`() {
        val lua =
            transpileSource(
                """
                fun heal(h: AbilityHolder) {
                    (0 until h.abilityCount)
                        .mapNotNull { h.getAbilityByIndex(it) }
                        .filter { it.isAlive }
                        .forEach { it.health = 100 }
                }
                """.trimIndent(),
            )
        // Element-preserving `.filter {}` keeps the mapped element type through to `.forEach {}`.
        assertTrue(lua.contains(":SetHealth("), "it.health = 100 must resolve to the @NativeName setter:\n$lua")
    }

    @Test
    fun `a local bound to a firstOrNull terminal op is typed as the element`() {
        val lua =
            transpileSource(
                """
                fun firstAlive(h: AbilityHolder): Boolean {
                    val chosen =
                        (0 until h.abilityCount)
                            .mapNotNull { h.getAbilityByIndex(it) }
                            .firstOrNull { it.isAlive }
                    if (chosen != null) {
                        return chosen.isAlive
                    }
                    return false
                }
                """.trimIndent(),
            )
        // `chosen` is typed as the mapped element (BaseNPC), so `chosen.isAlive` resolves to the getter.
        assertTrue(
            lua.contains("chosen:IsAlive()"),
            "the firstOrNull result must be typed as the element so its @NativeName getter resolves:\n$lua",
        )
    }
}
