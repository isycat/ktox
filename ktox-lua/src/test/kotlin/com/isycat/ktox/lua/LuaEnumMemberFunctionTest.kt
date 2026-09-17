package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Member functions declared in an enum's body, EXECUTED under LuaJ.
 *
 * An entry is a bare value at runtime, with nothing to dispatch a member on, so ktox refused these outright (pocket2,
 * UnitDataEnums.kt `RoundParity.holds`). They are lowered to the function a person would write by hand instead: one
 * that takes the entry, called statically, since the enum type is known at every call site.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaEnumMemberFunctionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-enum-member").toFile()

    private enum class RoundParity {
        EVEN,
        ODD,
        ;

        fun holds(round: Int): Boolean = (round % 2 == 0) == (this == EVEN)
    }

    private enum class Tier(
        val weight: Int,
    ) {
        LOW(1),
        HIGH(5),
        ;

        fun scaled(x: Int): Int = weight * x

        fun label(): String = name.lowercase() + ordinal

        fun twice(): String = label() + "/" + label()

        fun describe(): String {
            val kind =
                when (this) {
                    LOW -> "cheap"
                    HIGH -> "dear"
                }
            return kind + ":" + scaled(2)
        }

        companion object {
            fun best(): Int = HIGH.scaled(10)
        }
    }

    private fun runProbe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message} // $lua" }
    }

    private val tier =
        """
        enum class Tier(val weight: Int) {
            LOW(1),
            HIGH(5),
            ;

            fun scaled(x: Int): Int = weight * x

            fun label(): String = name.lowercase() + ordinal

            fun twice(): String = label() + "/" + label()

            fun describe(): String {
                val kind =
                    when (this) {
                        LOW -> "cheap"
                        HIGH -> "dear"
                    }
                return kind + ":" + scaled(2)
            }

            companion object {
                fun best(): Int = HIGH.scaled(10)
            }
        }
        """.trimIndent()

    @Test
    fun `a member function reading this is called on an entry`() {
        assertEquals(
            "" + RoundParity.EVEN.holds(3) + "," + RoundParity.ODD.holds(3) + "," + RoundParity.EVEN.holds(4),
            runProbe(
                """
                enum class RoundParity {
                    EVEN,
                    ODD,
                    ;

                    fun holds(round: Int): Boolean = (round % 2 == 0) == (this == EVEN)
                }

                fun probe(): String =
                    "" + RoundParity.EVEN.holds(3) + "," + RoundParity.ODD.holds(3) + "," + RoundParity.EVEN.holds(4)
                """,
            ),
        )
    }

    @Test
    fun `a member function reads a constructor property`() {
        assertEquals(
            "" + Tier.HIGH.scaled(3) + "," + Tier.LOW.scaled(3),
            runProbe(tier + "\n\nfun probe(): String = \"\" + Tier.HIGH.scaled(3) + \",\" + Tier.LOW.scaled(3)\n"),
        )
    }

    @Test
    fun `a member function reads name and ordinal, and one member calls another`() {
        assertEquals(
            Tier.HIGH.twice() + "," + Tier.LOW.label(),
            runProbe(tier + "\n\nfun probe(): String = Tier.HIGH.twice() + \",\" + Tier.LOW.label()\n"),
        )
    }

    @Test
    fun `a member function with a block body and a when on this`() {
        assertEquals(
            Tier.LOW.describe() + "," + Tier.HIGH.describe(),
            runProbe(tier + "\n\nfun probe(): String = Tier.LOW.describe() + \",\" + Tier.HIGH.describe()\n"),
        )
    }

    @Test
    fun `a member function called on a variable, in a lambda and through a safe call`() {
        val t: Tier? = Tier.HIGH
        val none: Tier? = null
        assertEquals(
            "" + Tier.entries.map { it.scaled(2) } + "," + t?.scaled(4) + "," + none?.scaled(4),
            runProbe(
                tier + "\n\n" +
                    "fun pick(b: Boolean): Tier? = if (b) Tier.HIGH else null\n\n" +
                    "fun probe(): String {\n" +
                    "    val t = pick(true)\n" +
                    "    val none = pick(false)\n" +
                    "    return \"\" + Tier.entries.map { it.scaled(2) } + \",\" + t?.scaled(4) + \",\" + none?.scaled(4)\n" +
                    "}\n",
            ),
        )
    }

    private class Offer(
        val name: String,
        val rounds: RoundParity?,
    )

    private fun pickParity(b: Boolean): RoundParity? = if (b) RoundParity.EVEN else null

    private fun booleanSafeCalls(): String {
        val p = pickParity(true)
        val none = pickParity(false)
        val offers = listOf(Offer("a", RoundParity.EVEN), Offer("b", RoundParity.ODD), Offer("c", null))
        val dealt = offers.filter { it.rounds?.holds(3) != false }.map { it.name }
        return "" + p?.holds(3) + "," + p?.holds(4) + "," + none?.holds(3) + "," + (p?.holds(3) == false) + "," + dealt
    }

    // pocket2's own shape (PocketBoard, UnitTierConfig): `it.rounds?.holds(r) != false` keeps an offer unless its rounds
    // rule it out. Lua guards a safe call with `and ... or nil` unless core types the call Boolean, and that idiom turns
    // a false into nil: the lowered call was never typed, so every offer was kept.
    @Test
    fun `a Boolean member through a safe call answers false, not null`() {
        assertEquals(
            booleanSafeCalls(),
            runProbe(
                """
                enum class RoundParity {
                    EVEN,
                    ODD,
                    ;

                    fun holds(round: Int): Boolean = (round % 2 == 0) == (this == EVEN)
                }

                class Offer(val name: String, val rounds: RoundParity?)

                fun pickParity(b: Boolean): RoundParity? = if (b) RoundParity.EVEN else null

                fun probe(): String {
                    val p = pickParity(true)
                    val none = pickParity(false)
                    val offers = listOf(Offer("a", RoundParity.EVEN), Offer("b", RoundParity.ODD), Offer("c", null))
                    val dealt = offers.filter { it.rounds?.holds(3) != false }.map { it.name }
                    return "" + p?.holds(3) + "," + p?.holds(4) + "," + none?.holds(3) + "," + (p?.holds(3) == false) + "," + dealt
                }
                """,
            ),
        )
    }

    @Test
    fun `a companion function calls a member function`() {
        assertEquals(
            "" + Tier.best(),
            runProbe(tier + "\n\nfun probe(): String = \"\" + Tier.best()\n"),
        )
    }

    private enum class Level(
        val base: Int,
    ) {
        ONE(1),
        TWO(2),
        ;

        fun boosted(): Int = base + BONUS + bonusFor(this)

        companion object {
            const val BONUS = 10

            fun bonusFor(level: Level): Int = level.ordinal * 100
        }
    }

    @Test
    fun `a member function reads the companion`() {
        assertEquals(
            "" + Level.ONE.boosted() + "," + Level.TWO.boosted(),
            runProbe(
                """
                enum class Level(val base: Int) {
                    ONE(1),
                    TWO(2),
                    ;

                    fun boosted(): Int = base + BONUS + bonusFor(this)

                    companion object {
                        const val BONUS = 10

                        fun bonusFor(level: Level): Int = level.ordinal * 100
                    }
                }

                fun probe(): String = "" + Level.ONE.boosted() + "," + Level.TWO.boosted()
                """,
            ),
        )
    }

    @Test
    fun `a call in another file reaches the member, whichever file is lowered first`() {
        val enumFile =
            File(tempDir, "Tiers.kt").apply {
                writeText(tier)
            }
        val useFile =
            File(tempDir, "Use.kt").apply {
                writeText("fun probe(): String = \"\" + Tier.HIGH.scaled(7) + \",\" + Tier.LOW.twice()\n")
            }
        val transpiler = KotlinToLuaTranspiler()
        val (useLua, enumLua) =
            try {
                val all = listOf(enumFile, useFile)
                // The call site's file first: the member has not moved out yet when its call is named.
                val use = transpiler.transpile(useFile, allSourceFiles = all)
                use to transpiler.transpile(enumFile, allSourceFiles = all)
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        val actual =
            runCatching {
                for ((lua, name) in listOf(enumLua to "Tiers.lua", useLua to "Use.lua")) {
                    val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
                    globals.load(chunk, name).call()
                }
                globals.get("probe").call().tojstring()
            }.getOrElse { "!! ${it.message} // $useLua // $enumLua" }
        assertEquals("" + Tier.HIGH.scaled(7) + "," + Tier.LOW.twice(), actual)
    }

    private fun applyTo(f: (Tier, Int) -> Int): Int = f(Tier.HIGH, 3)

    @Test
    fun `an unbound reference to a member is passed as a function`() {
        assertEquals(
            "" + applyTo(Tier::scaled),
            runProbe(
                tier + "\n\n" +
                    "fun applyTo(f: (Tier, Int) -> Int): Int = f(Tier.HIGH, 3)\n\n" +
                    "fun probe(): String = \"\" + applyTo(Tier::scaled)\n",
            ),
        )
    }

    @Test
    fun `an override and a bound reference to a member are refused, not dropped`() {
        val overriding =
            runCatching {
                runProbe(
                    """
                    interface Named {
                        fun title(): String
                    }

                    enum class Kind : Named {
                        A,
                        ;

                        override fun title(): String = "a"
                    }

                    fun probe(): String = Kind.A.title()
                    """,
                )
            }
        kotlin.test.assertContains(overriding.exceptionOrNull()?.message.orEmpty(), "cannot be lowered")
        val referenced =
            runCatching {
                runProbe(
                    tier + "\n\n" +
                        "fun apply1(f: (Int) -> Int): Int = f(3)\n\n" +
                        "fun probe(): String = \"\" + apply1(Tier.HIGH::scaled)\n",
                )
            }
        kotlin.test.assertContains(referenced.exceptionOrNull()?.message.orEmpty(), "not lowered yet")
    }
}
