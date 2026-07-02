package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Element-type inference must flow THROUGH A LOCAL bound to a collection chain: splitting
 * `(0 until n).mapNotNull { … }.firstOrNull { it.member }` into `val kit = …; kit.firstOrNull { … }`
 * must type the lambda `it` (and the terminal-op RESULT) identically to the direct chain.
 */
class ChainLocalElementTypeTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-chain-local-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `lambda it and terminal-op results type through a chain-bound local`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    fun pick(h: AbilityHolder): Boolean {
                        val kit = (0 until h.abilityCount).mapNotNull { h.getAbilityByIndex(it) }
                        val chosen = kit.firstOrNull { it.isAlive }
                        chosen?.removeSelf()
                        return kit.any { it.isAlive }
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        assertTrue(lua.contains("it:IsAlive()"), "lambda `it` over the LOCAL must resolve natives:\n$lua")
        assertTrue(lua.contains("chosen:RemoveSelf()"), "terminal-op result must carry the element type:\n$lua")
    }
}
