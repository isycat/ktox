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
    fun `value-class dot-value unwraps on a CLASSPATH property chain`() {
        // The compiled getter is name-mangled and returns the ERASED primitive, so the JVM
        // getter lookup types `u.entityIndex` as `int` — only kotlin metadata sees the value
        // class. pocket2 shape: `battleMap[unit.entityIndex.value]`.
        val lua =
            transpileSource(
                """
                import game.IndexedCompiled

                fun read(u: IndexedCompiled): Int {
                    return u.entityIndex.value
                }

                fun readCall(u: IndexedCompiled): Int {
                    return u.nextIndex().value
                }
                """,
            )
        assertTrue(
            lua.contains("return u.entityIndex") && !lua.contains("entityIndex.value"),
            "classpath value-class property read must erase .value:\n$lua",
        )
        assertTrue(
            !lua.contains("nextIndex().value") && !lua.contains("nextIndex():value"),
            "classpath value-class call-result read must erase .value:\n$lua",
        )
    }

    @Test
    fun `value-class dot-value unwraps on a lambda param from a mapped collection chain`() {
        // pocket2 shape: `BOARDS.values.map { it }.filter { b -> b.playerId.value != 0 }`.
        val lua =
            transpileSource(
                """
                import game.CompiledEntityIndex

                class Board(val playerId: CompiledEntityIndex)

                object Game2 {
                    val BOARDS: Map<String, Board> = mapOf()
                }

                fun liveBoards(): List<Board> {
                    return Game2.BOARDS.values.map { it }.filter { b -> b.playerId.value != 0 }
                }
                """,
            )
        assertTrue(
            !lua.contains("playerId.value"),
            "value-class read on a chained-lambda param must erase .value:\n$lua",
        )
    }

    @Test
    fun `value-class dot-value unwraps on a nested lambda param`() {
        // pocket2 shape: `battles.forEach { b -> b.getUnitIndices().forEach { eid -> map[eid.value] = b } }`.
        val lua =
            transpileSource(
                """
                import game.CompiledEntityIndex

                class Battle2 {
                    fun getUnitIndices(): List<CompiledEntityIndex> = listOf()
                }

                fun index(battles: List<Battle2>, map: MutableMap<Int, Battle2>) {
                    battles.forEach { b ->
                        b.getUnitIndices().forEach { eid -> map[eid.value] = b }
                    }
                }
                """,
            )
        assertTrue(
            !lua.contains("eid.value"),
            "value-class read on a nested-lambda param must erase .value:\n$lua",
        )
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
