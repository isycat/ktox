package com.isycat.ktox.lua

import com.isycat.ktox.lua.fixtures.EngineOrder
import com.isycat.ktox.lua.fixtures.EngineTeam
import org.luaj.vm2.Globals
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What an ENGINE enum's value knows about itself, EXECUTED under LuaJ with the engine's globals defined.
 *
 * Such a value is the engine's own number at run time ([EngineTeam] is a `@NativeName` enum, as every dota binding's
 * enum is), so everything the Kotlin enum answers from its declaration was dead or wrong in the emitted lua, and
 * silently: `"" + team` and `team.toString()` printed the number where Kotlin prints the entry's name, a list or a map
 * holding one printed the numbers, `.name` and `.ordinal` read a member of a number (nil), and `entries`, `values()`
 * and `valueOf` read a table no VM defines. Core lowers each of them from the declaration on the classpath.
 *
 * Every expected value is what the same Kotlin answers in this JVM, where the fixture is an ordinary Kotlin enum.
 */
class LuaNativeEnumMembersTest {
    /** The globals the engine defines for the fixtures' entries — the numbers a value of one IS. */
    private val engineGlobals =
        listOf(
            "ENGINE_TEAM_FIRST = 2",
            "ENGINE_TEAM_GOODGUYS = 2",
            "ENGINE_TEAM_BADGUYS = 3",
            "ENGINE_TEAM_NEUTRALS = 4",
            "ENGINE_ORDER_NONE = 0",
            "ENGINE_ORDER_MOVE = 1",
            "ENGINE_ORDER_STOP = 2",
        ).joinToString(" ")

    private fun transpile(source: String): String {
        val dir = Files.createTempDirectory("ktox-lua-native-enum").toFile()
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(dir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
            dir.deleteRecursively()
        }
    }

    private fun load(lua: String): Globals {
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        globals.load(engineGlobals, "engine.lua").call()
        // Only the ktox-lib require this harness loads itself is dropped; every `ktox_require` the file wrote stays,
        // so a require of a module no VM has fails here (LuaHostDeclaredTypeRequireTest pins that on its own).
        val body = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n")
        globals.load(body, "Test.lua").call()
        return globals
    }

    /** Runs `probe(team)` on the emitted lua, with [team]'s engine value as the argument. */
    private fun run(
        source: String,
        team: EngineTeam?,
    ): String {
        val lua = transpile(source)
        val globals = load(lua)
        val argument = if (team == null) org.luaj.vm2.LuaValue.NIL else org.luaj.vm2.LuaValue.valueOf(team.value)
        return runCatching { globals.get("probe").call(argument).tojstring() }
            .getOrElse { "!! ${it.message}" }
            .also { if (it.startsWith("!!")) error("probe failed: $it\n$lua") }
    }

    @Test
    fun `a value's name, ordinal and toString are the entry's, not the engine's number`() {
        val source =
            """
            import com.isycat.ktox.lua.fixtures.EngineTeam

            fun probe(team: EngineTeam): String =
                team.name + "," + team.ordinal + "," + team.toString() + "," + team + ",${'$'}{team}"
            """
        for (team in listOf(EngineTeam.BADGUYS, EngineTeam.NEUTRALS)) {
            val expected = team.name + "," + team.ordinal + "," + team.toString() + "," + team + ",${team}"
            assertEquals(expected, run(source, team), "for $team")
        }
    }

    @Test
    fun `a nullable value prints null and answers null, as Kotlin does`() {
        val source =
            """
            import com.isycat.ktox.lua.fixtures.EngineTeam

            fun probe(team: EngineTeam?): String = "" + team + "," + team?.name + "," + team?.ordinal
            """
        val team: EngineTeam? = null
        assertEquals("" + team + "," + team?.name + "," + team?.ordinal, run(source, null))
        val badguys: EngineTeam? = EngineTeam.BADGUYS
        assertEquals("" + badguys + "," + badguys?.name + "," + badguys?.ordinal, run(source, EngineTeam.BADGUYS))
    }

    @Test
    fun `entries, values and valueOf are the declaration's, and a list or map of values prints their names`() {
        val source =
            """
            import com.isycat.ktox.lua.fixtures.EngineOrder
            import com.isycat.ktox.lua.fixtures.EngineTeam

            fun probe(team: EngineTeam): String =
                "" + EngineOrder.entries.size + "," + EngineOrder.entries.map { it.name } + "," +
                    EngineOrder.values().size + "," + EngineOrder.valueOf("STOP") + "," +
                    enumValues<EngineOrder>().size + "," + enumValueOf<EngineOrder>("MOVE") + "," +
                    listOf(team, EngineTeam.NEUTRALS) + "," + mapOf(team to 1) + "," + (team to 2) + "," +
                    listOf(team).joinToString()
            """
        val team = EngineTeam.BADGUYS
        val expected =
            "" + EngineOrder.entries.size + "," + EngineOrder.entries.map { it.name } + "," +
                EngineOrder.values().size + "," + EngineOrder.valueOf("STOP") + "," +
                enumValues<EngineOrder>().size + "," + enumValueOf<EngineOrder>("MOVE") + "," +
                listOf(team, EngineTeam.NEUTRALS) + "," + mapOf(team to 1) + "," + (team to 2) + "," +
                listOf(team).joinToString()
        assertEquals(expected, run(source, team))
    }

    @Test
    fun `valueOf refuses a name the enum has not got, as Kotlin does`() {
        val source =
            """
            import com.isycat.ktox.lua.fixtures.EngineOrder
            import com.isycat.ktox.lua.fixtures.EngineTeam

            fun probe(team: EngineTeam): String =
                try {
                    EngineOrder.valueOf("NOPE").name
                } catch (e: IllegalArgumentException) {
                    "refused"
                }
            """
        val expected =
            try {
                EngineOrder.valueOf("NOPE").name
            } catch (e: IllegalArgumentException) {
                "refused"
            }
        assertEquals(expected, run(source, EngineTeam.BADGUYS))
    }

    @Test
    fun `an order comparison and compareTo answer by the entries' order`() {
        val source =
            """
            import com.isycat.ktox.lua.fixtures.EngineOrder

            fun probe(ignored: EngineOrder): String =
                "" + (EngineOrder.NONE < EngineOrder.STOP) + "," + EngineOrder.STOP.compareTo(EngineOrder.NONE) + "," +
                    EngineOrder.entries.sortedByDescending { it.ordinal }.map { it.name }
            """
        val expected =
            "" + (EngineOrder.NONE < EngineOrder.STOP) + "," + EngineOrder.STOP.compareTo(EngineOrder.NONE) + "," +
                EngineOrder.entries.sortedByDescending { it.ordinal }.map { it.name }
        assertEquals(expected, run(source, EngineOrder.NONE.let { EngineTeam.BADGUYS }))
    }

    @Test
    fun `an entry the engine gives another entry's value answers its own name where it is named`() {
        // The engine's ENGINE_TEAM_FIRST IS ENGINE_TEAM_GOODGUYS. A CONSTANT says which entry it is, so it answers its
        // own name; a value carries only the number, and answers the name that is not the range marker.
        val source =
            """
            import com.isycat.ktox.lua.fixtures.EngineTeam

            fun probe(team: EngineTeam): String =
                EngineTeam.FIRST.name + "," + EngineTeam.FIRST.ordinal + "," +
                    (EngineTeam.FIRST < EngineTeam.GOODGUYS) + "," + team.name
            """
        val expected =
            EngineTeam.FIRST.name + "," + EngineTeam.FIRST.ordinal + "," +
                (EngineTeam.FIRST < EngineTeam.GOODGUYS) + "," + EngineTeam.GOODGUYS.name
        // The argument is the engine's 2, which is both FIRST and GOODGUYS: the name a VALUE answers is GOODGUYS.
        assertEquals(expected, run(source, EngineTeam.FIRST))
    }

    @Test
    fun `a data class holding a value prints the entry's name, as Kotlin does`() {
        val source =
            """
            import com.isycat.ktox.lua.fixtures.EngineTeam

            data class Pick(val team: EngineTeam, val rank: Int)

            fun probe(team: EngineTeam): String = "" + Pick(team, 3)
            """
        assertEquals("" + Pick(EngineTeam.NEUTRALS, 3), run(source, EngineTeam.NEUTRALS))
    }

    private data class Pick(
        val team: EngineTeam,
        val rank: Int,
    )
}
