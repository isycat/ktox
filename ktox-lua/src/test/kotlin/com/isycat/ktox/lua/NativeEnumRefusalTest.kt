package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import com.isycat.ktox.lua.fixtures.EngineAmbiguous
import com.isycat.ktox.lua.fixtures.EngineTeam
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * What a NATIVE enum's lowering REFUSES, and what it must not.
 *
 * A value of such an enum is the engine's number, and two facts about it have no answer in the emitted code: which
 * entry a value shared between entries came from ([EngineAmbiguous]), and Kotlin's order for an enum whose numbers do
 * not rise with its declaration ([EngineTeam], whose FIRST and GOODGUYS are one number). Both are refused at transpile
 * time with the site and a way to say what was meant — never answered with a guess, and never left to print a number.
 *
 * Each refused spelling gets its own case: a source that mixes one with the rest fails at the refusal, so the rest was
 * never transpiled at all.
 */
class NativeEnumRefusalTest {
    private fun transpile(source: String): String {
        val dir = Files.createTempDirectory("ktox-lua-native-enum-refusal").toFile()
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(dir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
            dir.deleteRecursively()
        }
    }

    @Test
    fun `an identity read on a value whose entries share it is refused`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import com.isycat.ktox.lua.fixtures.EngineAmbiguous

                    fun probe(flag: EngineAmbiguous): String = flag.name
                    """,
                )
            }
        assertContains(ex.message!!, "EngineAmbiguous.ONE")
        assertContains(ex.message!!, "EngineAmbiguous.OTHER")
    }

    @Test
    fun `a constant of such an enum still answers its own name`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.lua.fixtures.EngineAmbiguous

                fun probe(): String = EngineAmbiguous.OTHER.name
                """,
            )
        // The constant says which entry it is, so nothing is ambiguous about it: the name is folded in.
        assertContains(lua, "\"${EngineAmbiguous.OTHER.name}\"")
    }

    @Test
    fun `sorting values of an enum whose numbers disagree with its order is refused`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import com.isycat.ktox.lua.fixtures.EngineTeam

                    fun probe(teams: List<EngineTeam>): Int = teams.sorted().size
                    """,
                )
            }
        assertContains(ex.message!!, "EngineTeam")
        assertContains(ex.message!!, "sorted")
    }

    @Test
    fun `sorting by the ordinal is not refused, since that is Kotlin's own order`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.lua.fixtures.EngineTeam

                fun probe(teams: List<EngineTeam>): Int = teams.sortedBy { it.ordinal }.size
                """,
            )
        // The advice the refusal gives has to work: the selector answers the Int the lowering writes, not a value.
        assertContains(lua, "function probe(")
    }

    @Test
    fun `a string conversion of a CLASSPATH type that holds a value is refused`() {
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import com.isycat.ktox.lua.fixtures.TeamPick

                    fun probe(pick: TeamPick): String = "" + pick
                    """,
                )
            }
        // TeamPick is a data class in a jar: its toString prints the field, and ktox emits nothing for it to change.
        assertContains(ex.message!!, "EngineTeam")
        assertContains(ex.message!!, "TeamPick")
    }

    @Test
    fun `a string conversion of a type the sources declare is not refused`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.lua.fixtures.EngineTeam

                data class Pick(val team: EngineTeam, val rank: Int)

                fun probe(pick: Pick): String = "" + pick
                """,
            )
        // ktox emits this one, and the lowering wrote its toString: the name is in the emitted module.
        assertContains(lua, "\"${EngineTeam.BADGUYS.name}\"")
    }
}
