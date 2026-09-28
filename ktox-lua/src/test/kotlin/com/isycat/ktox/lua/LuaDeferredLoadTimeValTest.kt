package com.isycat.ktox.lua

import org.luaj.vm2.Globals
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * pocket2 (2026-09-28): a companion's `val SHARPENERS = listOf(Focus::class, Cheer::class, Laser::class)` came out with a
 * nil in it, because it was evaluated as its module loaded while the module declaring Cheer was still half-loaded in a
 * require cycle. Kotlin initializes an object or a companion when it is first used, and a class reference is never null
 * there. Core now initializes such a val on its first read (a companion's and an object's), so the
 * module holding them loads FIRST here - the classes it names still nil globals - and every read afterwards answers Kotlin's.
 */
class LuaDeferredLoadTimeValTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-deferred-vals").toFile()

    @AfterTest
    fun cleanUp() {
        tempDir.deleteRecursively()
    }

    private val movesSource =
        """
        package demo

        class PsychUp(val name: String) {
            fun count(): Int = SHARPENERS.size

            fun copies(kind: Any): Boolean = SHARPENERS.contains(kind)

            companion object {
                val SHARPENERS = listOf(Focus::class, Cheer::class, Laser::class)
                val LIMIT = 3
            }
        }

        object Registry {
            val kinds = listOf(Cheer::class, Laser::class)

            fun size(): Int = kinds.size
        }

        fun report(): String {
            val p = PsychUp("up")
            return "" + p.count() + "," + p.copies(Cheer::class) + "," + Registry.size() + "," + PsychUp.SHARPENERS.size +
                "," + PsychUp.LIMIT
        }
        """

    private val conditionsSource =
        """
        package demo

        open class Focus

        class Cheer : Focus()

        class Laser : Focus()
        """

    private fun emitted(): Pair<String, String> {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val files =
                mapOf("Moves.kt" to movesSource, "Conditions.kt" to conditionsSource)
                    .mapValues { (name, source) -> File(tempDir, name).apply { writeText(source.trimIndent()) } }
            val symbolIndex = transpiler.buildSymbolIndex(files.values, sourceDirs = listOf(tempDir))
            fun emit(name: String): String =
                transpiler
                    .transpile(files.getValue(name), symbolIndex = symbolIndex, allSourceFiles = files.values)
                    .lineSequence()
                    .filterNot { it.startsWith("require(") || it.startsWith("ktox_require(") || it.startsWith("ktox_sourcemap_traceback(") }
                    .joinToString("\n")
            return emit("Moves.kt") to emit("Conditions.kt")
        } finally {
            transpiler.close()
        }
    }

    private fun globals(): Globals =
        JsePlatform.standardGlobals().also { g ->
            g.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        }

    @Test
    fun `class references a module holds load before the classes it names and still read every class`() {
        val (moves, conditions) = emitted()
        val g = globals()
        // The cycle's shape: the module holding the references runs first, every class it names a nil global.
        g.load(moves, "Moves.lua").call()
        g.load(conditions, "Conditions.lua").call()
        val out =
            g
                .load(
                    "return report()",
                    "probe.lua",
                ).call()
                .tojstring()
        assertEquals("3,true,2,3,3", out, "Moves.lua:\n$moves")
    }

    @Test
    fun `the public names hold the values once the root require settles`() {
        // pocket2's sim harness reads `fieldEffects` as the GLOBAL it is: a deferred val's name is its module's face, and
        // hand-written lua and the engine read the name. Loaded through ktox_require, as the game loads it, the names are
        // set when that require settles.
        val (moves, conditions) = emitted()
        val g = globals()
        g.load(conditions, "Conditions.lua").call()
        g.set("__moves_src", org.luaj.vm2.LuaValue.valueOf(moves))
        val out =
            g
                .load(
                    """
                    package.preload["moves-root"] = load(__moves_src, "Moves.lua")
                    ktox_require("moves-root")
                    return #PsychUp.SHARPENERS .. "," .. #Registry.kinds
                    """,
                    "harness.lua",
                ).call()
                .tojstring()
        assertEquals("3,2", out, "Moves.lua:\n$moves")
    }
}
