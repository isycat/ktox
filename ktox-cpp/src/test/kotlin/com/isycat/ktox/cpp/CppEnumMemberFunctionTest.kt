package com.isycat.ktox.cpp

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

/**
 * Member functions declared in an enum's body, EXECUTED under zig c++.
 *
 * An entry is a bare value at runtime, with nothing to dispatch a member on, so ktox refused these outright (pocket2,
 * UnitDataEnums.kt `RoundParity.holds`). They are lowered to the function a person would write by hand instead: one
 * that takes the entry, called statically, since the enum type is known at every call site.
 *
 * This backend builds an enum as bare `enum class` values, with no `ordinal`, `name`, constructor properties or
 * companion members yet, so the shapes here are the lua and JS twins' (LuaEnumMemberFunctionTest,
 * JsEnumMemberFunctionTest) that need none of those.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class CppEnumMemberFunctionTest {
    private enum class RoundParity {
        EVEN,
        ODD,
        ;

        fun holds(round: Int): Boolean = (round % 2 == 0) == (this == EVEN)
    }

    private enum class Dir {
        UP,
        DOWN,
        ;

        fun sign(): Int =
            when (this) {
                UP -> 1
                DOWN -> -1
            }

        fun twice(): Int = sign() + sign()
    }

    private fun pick(b: Boolean): Dir? = if (b) Dir.UP else null

    private fun applyTo(f: (Dir) -> Int): Int = f(Dir.DOWN)

    private val dir =
        """
        enum class Dir {
            UP,
            DOWN,
            ;

            fun sign(): Int =
                when (this) {
                    UP -> 1
                    DOWN -> -1
                }

            fun twice(): Int = sign() + sign()
        }
        """.trimIndent()

    @Test
    fun `a member function reading this is called on an entry`() {
        CppExecutionHarness.assertProbe(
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
            "" + RoundParity.EVEN.holds(3) + "," + RoundParity.ODD.holds(3) + "," + RoundParity.EVEN.holds(4),
        )
    }

    @Test
    fun `a member function with a when on this, and one member calling another`() {
        CppExecutionHarness.assertProbe(
            dir + "\n\nfun probe(): String = \"\" + Dir.UP.twice() + \",\" + Dir.DOWN.twice()\n",
            "" + Dir.UP.twice() + "," + Dir.DOWN.twice(),
        )
    }

    @Test
    fun `a member function called on a variable and through a safe call`() {
        val d = pick(true)
        val n = pick(false)
        CppExecutionHarness.assertProbe(
            dir + "\n\n" +
                "fun pick(b: Boolean): Dir? = if (b) Dir.UP else null\n\n" +
                "fun probe(): String {\n" +
                "    val d = pick(true)\n" +
                "    val n = pick(false)\n" +
                "    return \"\" + d?.sign() + \",\" + n?.sign() + \",\" + Dir.DOWN.sign()\n" +
                "}\n",
            "" + d?.sign() + "," + n?.sign() + "," + Dir.DOWN.sign(),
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
    // rule it out. The lua twin turned that false into nil; this pins the same program here.
    @Test
    fun `a Boolean member through a safe call answers false, not null`() {
        CppExecutionHarness.assertProbe(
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
            booleanSafeCalls(),
        )
    }

    @Test
    fun `an unbound reference to a member is passed as a function`() {
        CppExecutionHarness.assertProbe(
            dir + "\n\n" +
                "fun applyTo(f: (Dir) -> Int): Int = f(Dir.DOWN)\n\n" +
                "fun probe(): String = \"\" + applyTo(Dir::sign)\n",
            "" + applyTo(Dir::sign),
        )
    }

    private fun refusal(source: String): String {
        val file = File(Files.createTempDirectory("ktox-cpp-enum-member").toFile(), "Test.kt").apply { writeText(source) }
        val transpiler = KotlinToCppTranspiler()
        return try {
            assertFailsWith<KtoxUnsupportedException> { transpiler.transpile(file, allSourceFiles = listOf(file)) }
                .message
                .orEmpty()
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun `an override and a bound reference to a member are refused, not dropped`() {
        assertContains(
            refusal(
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
                """.trimIndent(),
            ),
            "cannot be lowered",
        )
        assertContains(
            refusal(dir + "\n\nfun apply1(f: () -> Int): Int = f()\n\nfun probe(): String = \"\" + apply1(Dir.UP::sign)\n"),
            "not lowered yet",
        )
    }
}
