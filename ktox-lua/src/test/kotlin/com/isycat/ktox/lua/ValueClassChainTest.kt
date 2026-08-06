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

    /** Writes each (name → source) pair and transpiles [mainName] with all files visible. */
    private fun transpileFiles(
        mainName: String,
        files: Map<String, String>,
    ): String {
        val onDisk = files.mapValues { (name, source) -> File(tempDir, name).apply { writeText(source.trimIndent()) } }
        return transpiler.transpile(onDisk.getValue(mainName), allSourceFiles = onDisk.values)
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
    fun `value-class dot-value unwraps on a property inherited from a classpath base`() {
        // pocket2 shape: `interface PocketUnit : BaseNPCCreature` — entityIndex is INHERITED
        // from the jar type; the property lookup must walk the source owner's supertypes.
        val lua =
            transpileSource(
                """
                import game.CompiledIndexedBase

                interface Unit4 : CompiledIndexedBase

                fun read(u: Unit4): Int {
                    return u.entityIndex.value
                }
                """,
            )
        assertTrue(
            !lua.contains("entityIndex.value") && !lua.contains("entityIndex().value"),
            "value-class property inherited from a classpath base must erase .value:\n$lua",
        )
    }

    @Test
    fun `value-class element type qualifies against the declaring file`() {
        // pocket2 shape: the CALLING file has NO import for the element type — it must qualify
        // against the DECLARING file's imports (`b.getUnitIndices()` from another file).
        val lua =
            transpileFiles(
                "Coordinator.kt",
                mapOf(
                    "Battle3.kt" to
                        """
                        import game.CompiledEntityIndex

                        interface Battle3 {
                            fun getUnitIndices(): List<CompiledEntityIndex>
                        }
                        """,
                    "Coordinator.kt" to
                        """
                        fun index(battles: List<Battle3>, map: MutableMap<Int, Battle3>) {
                            battles.forEach { b ->
                                b.getUnitIndices().forEach { eid -> map[eid.value] = b }
                            }
                        }
                        """,
                ),
            )
        assertTrue(
            !lua.contains("eid.value"),
            "element types must qualify against the declaring file's imports:\n$lua",
        )
    }

    @Test
    fun `value-class dot-value unwraps on a lambda param from a typed parameter collection`() {
        // pocket2 shape: `fun f(units: List<PocketUnit>) { units.map { u -> u.entityIndex.value } }`
        // — the collection receiver is a typed FUNCTION PARAMETER; property scans can't see it.
        val lua =
            transpileSource(
                """
                import game.CompiledIndexedBase

                interface Unit7 : CompiledIndexedBase

                object Util7 {
                    fun ids(units: List<Unit7>): List<Int> {
                        return units.map { u -> u.entityIndex.value }
                    }

                    fun spread(units: List<Unit7>, dist: MutableMap<Int, Int>) {
                        val sorted = units.sortedByDescending { it.hashCode() }
                        sorted.forEach { u -> dist[u.entityIndex.value] = 0 }
                    }

                    fun remainder(units: List<Unit7>, dist: MutableMap<Int, Int>, n: Int) {
                        val sorted = units.sortedByDescending { it.hashCode() }
                        for (i in 0 until n) {
                            val unit = sorted[i]
                            dist[unit.entityIndex.value] = 1
                        }
                    }
                }
                """,
            )
        assertTrue(
            !lua.contains("entityIndex.value") && !lua.contains("entityIndex().value"),
            "value-class read on params-collection lambda elements must erase .value:\n$lua",
        )
    }

    @Test
    fun `value-class dot-value unwraps on a for-loop variable`() {
        // pocket2 shape: `for (u in benchUnits) { benchIndices[u.entityIndex.value] = i }` —
        // the loop variable types from the range's element type (incl. inherited members).
        val lua =
            transpileSource(
                """
                import game.CompiledIndexedBase

                interface Unit5 : CompiledIndexedBase

                interface Holder5 {
                    var benchUnits: MutableList<Unit5>
                }

                class Board5 : Holder5 {
                    override var benchUnits: MutableList<Unit5> = mutableListOf()

                    fun index(map: MutableMap<Int, Int>) {
                        var i = 0
                        for (u in benchUnits) {
                            map[u.entityIndex.value] = i
                            i += 1
                        }
                    }
                }
                """,
            )
        assertTrue(
            !lua.contains("entityIndex.value") && !lua.contains("entityIndex().value"),
            "value-class read on a for-loop variable must erase .value:\n$lua",
        )
    }

    @Test
    fun `value-class dot-value unwraps on a this-member alias local`() {
        // pocket2 shape: `val caster = this.caster` (inherited classpath member), then
        // `caster.teamNumber.value`-style reads through the alias.
        val lua =
            transpileSource(
                """
                import game.CompiledIndexedBase

                abstract class Ability5 : CompiledIndexedBase {
                    fun read(): Int {
                        val self2 = this.entityIndex
                        return self2.value
                    }
                }
                """,
            )
        assertTrue(
            !lua.contains("self2.value"),
            "value-class read through a this-member alias must erase .value:\n$lua",
        )
    }

    @Test
    fun `value-class dot-value unwraps on a mapIndexed element from a source object function`() {
        // pocket2 shape: `units.mapIndexed { i, u -> UnitUtil.clone(u, …) }` then value-class
        // reads on the clones — the element type is the SOURCE object function's return type.
        val lua =
            transpileFiles(
                "Cloner.kt",
                mapOf(
                    "Util5.kt" to
                        """
                        import game.CompiledIndexedBase

                        interface Unit6 : CompiledIndexedBase

                        object UnitUtil5 {
                            fun clone(u: Unit6): Unit6 = u
                        }
                        """,
                    "Cloner.kt" to
                        """
                        fun cloneAll(units: List<Unit6>, ids: MutableMap<Int, Boolean>) {
                            val clones = units.map { u -> UnitUtil5.clone(u) }
                            clones.forEach { c -> ids[c.entityIndex.value] = true }
                        }
                        """,
                ),
            )
        assertTrue(
            !lua.contains("entityIndex.value") && !lua.contains("entityIndex().value"),
            "value-class read on mapped source-fn results must erase .value:\n$lua",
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
            // Identity for `.value` still holds; the chain's `!!` now carries the throwing null
            // check rather than erasing (#226).
            lua.contains("return ktox_notNull(self.unit).entityId") && !lua.contains("entityId.value"),
            "value-class .value must stay identity under the throwing !! chain:\n$lua",
        )
    }
}
