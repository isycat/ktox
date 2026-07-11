package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Lua parity for pocket2 KTOX-ISSUES #44 face (b): value-class `.value` reads must lower to
 * identity on `!!`-chained receivers, and SOURCE-declared value classes must erase exactly
 * like compiled ones (constructions already unwrapped; reads kept `.value` — nil at runtime).
 */
class ValueClassChainTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-value-chain-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `value-class dot-value unwraps through a not-null-asserted member chain`() {
        val lua =
            transpileSource(
                """
                value class EntityIndex(val value: Int)

                class Unit3(val entityId: EntityIndex)

                class Holder {
                    var unit: Unit3? = null

                    fun read(): Int {
                        return this.unit!!.entityId.value
                    }
                }
                """,
            )
        assertTrue(
            lua.contains("return self.unit.entityId") && !lua.contains("entityId.value"),
            "value-class .value must lower to identity through a !! chain:\n$lua",
        )
    }
}
