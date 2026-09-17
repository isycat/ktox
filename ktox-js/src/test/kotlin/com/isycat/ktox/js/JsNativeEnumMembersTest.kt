package com.isycat.ktox.js

import com.isycat.ktox.annotations.NativeName
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What an ENGINE enum's value knows about itself, EXECUTED on the V8 Panorama runs.
 *
 * Panorama exposes the engine's enums as objects keyed by the engine's names, so a value of one is a NUMBER, and
 * everything the Kotlin enum answers from its declaration was dead or wrong in the emitted JS, silently: `.name` and
 * `.ordinal` answered undefined, `compareTo` NaN, `"" + team` and `team.toString()` printed the number where Kotlin
 * prints the entry's name, and `entries`/`values()`/`valueOf` read members the engine's object has not got. Core
 * lowers each of them from the declaration on the classpath (the lua twin is LuaNativeEnumMembersTest).
 *
 * Every expected value is what the same Kotlin answers in this JVM, where the fixture is an ordinary Kotlin enum.
 */
class JsNativeEnumMembersTest {
    private fun transpile(source: String): String {
        val dir = Files.createTempDirectory("ktox-js-native-enum").toFile()
        return try {
            val file = File(dir, "Test.kt").apply { writeText(source.trimIndent()) }
            KotlinToJsTranspiler(useV8 = true).use { it.transpile(file, allSourceFiles = listOf(file)) }
        } finally {
            dir.deleteRecursively()
        }
    }

    /** The engine's own enum objects, as Panorama defines them for a layout's scripts. */
    private val engineObjects =
        """
        var EngineTeam_t = { ENGINE_TEAM_FIRST: 2, ENGINE_TEAM_GOODGUYS: 2, ENGINE_TEAM_BADGUYS: 3, ENGINE_TEAM_NEUTRALS: 4 };
        var EngineOrder_t = { ENGINE_ORDER_NONE: 0, ENGINE_ORDER_MOVE: 1, ENGINE_ORDER_STOP: 2 };
        """.trimIndent()

    private fun run(
        source: String,
        argument: String,
    ): String {
        val js = transpile(source)
        val result =
            V8TestEngine.run(
                listOf(engineObjects, KtoxJsRuntime.all, js, "console.log(String(probe($argument)));").joinToString("\n"),
            )
        return if (result.exitCode == 0) result.output.trim() else error("probe failed:\n${result.output}\n$js")
    }

    @Test
    fun `a value's name, ordinal, toString and printing are the entry's, not the engine's number`() {
        val source =
            """
            import com.isycat.ktox.js.EngineTeam

            fun probe(team: EngineTeam): String =
                team.name + "," + team.ordinal + "," + team.toString() + "," + team + ",${'$'}{team}"
            """
        for (team in listOf(EngineTeam.BADGUYS, EngineTeam.NEUTRALS)) {
            val expected = team.name + "," + team.ordinal + "," + team.toString() + "," + team + ",${team}"
            assertEquals(expected, run(source, "EngineTeam_t.ENGINE_TEAM_${team.name}"), "for $team")
        }
    }

    @Test
    fun `a nullable value prints null and answers null, as Kotlin does`() {
        val source =
            """
            import com.isycat.ktox.js.EngineTeam

            fun probe(team: EngineTeam?): String = "" + team + "," + team?.name + "," + team?.ordinal
            """
        val absent: EngineTeam? = null
        assertEquals("" + absent + "," + absent?.name + "," + absent?.ordinal, run(source, "null"))
        val badguys: EngineTeam? = EngineTeam.BADGUYS
        assertEquals(
            "" + badguys + "," + badguys?.name + "," + badguys?.ordinal,
            run(source, "EngineTeam_t.ENGINE_TEAM_BADGUYS"),
        )
    }

    @Test
    fun `entries, values and valueOf are the declaration's, and a list or map of values prints their names`() {
        val source =
            """
            import com.isycat.ktox.js.EngineOrder
            import com.isycat.ktox.js.EngineTeam

            fun probe(team: EngineTeam): String =
                "" + EngineOrder.entries.size + "," + EngineOrder.entries.map { it.name } + "," +
                    EngineOrder.values().size + "," + EngineOrder.valueOf("STOP") + "," +
                    enumValues<EngineOrder>().size + "," + enumValueOf<EngineOrder>("MOVE") + "," +
                    listOf(team, EngineTeam.NEUTRALS) + "," + mapOf(team to 1) + "," + (team to 2)
            """
        val team = EngineTeam.BADGUYS
        val expected =
            "" + EngineOrder.entries.size + "," + EngineOrder.entries.map { it.name } + "," +
                EngineOrder.values().size + "," + EngineOrder.valueOf("STOP") + "," +
                enumValues<EngineOrder>().size + "," + enumValueOf<EngineOrder>("MOVE") + "," +
                listOf(team, EngineTeam.NEUTRALS) + "," + mapOf(team to 1) + "," + (team to 2)
        assertEquals(expected, run(source, "EngineTeam_t.ENGINE_TEAM_BADGUYS"))
    }

    @Test
    fun `compareTo and an order comparison answer by the entries' order`() {
        val source =
            """
            import com.isycat.ktox.js.EngineOrder
            import com.isycat.ktox.js.EngineTeam

            fun probe(team: EngineTeam): String =
                "" + (EngineOrder.NONE < EngineOrder.STOP) + "," + EngineOrder.STOP.compareTo(EngineOrder.NONE)
            """
        val expected = "" + (EngineOrder.NONE < EngineOrder.STOP) + "," + EngineOrder.STOP.compareTo(EngineOrder.NONE)
        assertEquals(expected, run(source, "EngineTeam_t.ENGINE_TEAM_BADGUYS"))
    }

    @Test
    fun `an entry the engine gives another entry's value answers its own name where it is named`() {
        val source =
            """
            import com.isycat.ktox.js.EngineTeam

            fun probe(team: EngineTeam): String = EngineTeam.FIRST.name + "," + team.name
            """
        // The engine's ENGINE_TEAM_FIRST IS ENGINE_TEAM_GOODGUYS: a constant says which entry it is, a value does not.
        assertEquals(EngineTeam.FIRST.name + "," + EngineTeam.GOODGUYS.name, run(source, "EngineTeam_t.ENGINE_TEAM_FIRST"))
    }

    @Test
    fun `a data class holding a value prints the entry's name, as Kotlin does`() {
        val source =
            """
            import com.isycat.ktox.js.EngineTeam

            data class Pick(val team: EngineTeam, val rank: Int)

            fun probe(team: EngineTeam): String = "" + Pick(team, 3)
            """
        assertEquals("" + Pick(EngineTeam.NEUTRALS, 3), run(source, "EngineTeam_t.ENGINE_TEAM_NEUTRALS"))
    }

    private data class Pick(
        val team: EngineTeam,
        val rank: Int,
    )
}

/**
 * An ENGINE enum, shaped like the dota panorama bindings' own: the type names the engine's enum OBJECT and each entry
 * names that object's member, so a value of it is the member's NUMBER. [FIRST] is the engine's own range marker, which
 * shares [GOODGUYS]'s value.
 */
@NativeName("EngineTeam_t")
enum class EngineTeam(
    val value: Int,
) {
    @NativeName("ENGINE_TEAM_FIRST")
    FIRST(2),

    @NativeName("ENGINE_TEAM_GOODGUYS")
    GOODGUYS(2),

    @NativeName("ENGINE_TEAM_BADGUYS")
    BADGUYS(3),

    @NativeName("ENGINE_TEAM_NEUTRALS")
    NEUTRALS(4),
}

/** An engine enum with no aliases: every entry is a value of its own. */
@NativeName("EngineOrder_t")
enum class EngineOrder(
    val value: Int,
) {
    @NativeName("ENGINE_ORDER_NONE")
    NONE(0),

    @NativeName("ENGINE_ORDER_MOVE")
    MOVE(1),

    @NativeName("ENGINE_ORDER_STOP")
    STOP(2),
}
