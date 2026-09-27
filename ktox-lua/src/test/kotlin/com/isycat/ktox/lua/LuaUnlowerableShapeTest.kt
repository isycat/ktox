package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

/**
 * The declaration shapes no target can lower are rejected, not dropped.
 *
 * Every one below used to emit clean-looking output that answered a nil — or, worse, quietly
 * answered another declaration's value. An enum entry has no table to hang anything on (it IS its
 * first constructor value at runtime, which is what crosses the wire), and a construction site names
 * the class rather than the constructor it resolved to.
 */
class LuaUnlowerableShapeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-unlowerable").toFile()

    private fun transpile(source: String) {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun `two entries sharing a first constructor argument are rejected`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    enum class Tier(val rank: Int, val label: String) {
                        BRONZE(1, "bronze"),
                        SILVER(1, "silver"),
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "BRONZE")
        assertContains(failure.message ?: "", "SILVER")
    }

    @Test
    fun `entries with distinct first arguments are accepted`() {
        transpile(
            """
            enum class Tier(val rank: Int, val label: String) {
                BRONZE(1, "bronze"),
                SILVER(2, "silver"),
            }
            """,
        )
    }

    // An ordinary member function is lowered to a function taking the entry (LuaEnumMemberFunctionTest); an operator
    // one is not, because its call sites are tokens with no name to route.
    @Test
    fun `an operator member function on an enum is rejected`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    enum class Tier(val rank: Int) {
                        BRONZE(1),
                        SILVER(2),
                        ;

                        operator fun plus(other: Tier): Int = rank + other.rank
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "plus()")
    }

    @Test
    fun `a per-entry body is rejected`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    enum class Op(val id: String) {
                        ADD("add") {
                            override fun toString(): String = "+"
                        },
                        SUB("sub"),
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "ADD")
    }

    @Test
    fun `a secondary constructor beside no explicit primary constructor is rejected`() {
        // Beside an explicit primary constructor a secondary one lowers to a factory (KtoxLoweringPass); without one
        // there is no constructor for it to build through, and the class is refused as before.
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    class Pair {
                        var a: Int = 0
                        constructor(a: Int) {
                            this.a = a
                        }
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "SECONDARY")
    }
    @Test
    fun `an inner class reaching two levels out is rejected`() {
        // An inner class takes the class it is declared in as its outer instance (LuaLanguageShapes4Test executes
        // one); a member of the class outside THAT has no parameter to arrive through.
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    class Outer(val n: Int) {
                        inner class Mid {
                            inner class In {
                                fun get(): Int = n
                            }
                        }
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "two levels out")
    }

    @Test
    fun `a plain nested class is accepted`() {
        transpile(
            """
            class Outer {
                class Nested(val v: Int)
            }
            """,
        )
    }

    @Test
    fun `a classifier nested in an interface is rejected`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    interface Contract {
                        class Impl(val v: Int)
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "Impl")
    }

    @Test
    fun `a classifier nested in a value class is rejected`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    @JvmInline
                    value class V(val x: Int) {
                        class Nested(val n: Int)
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "Nested")
    }

    @Test
    fun `an enum taking an interface default is rejected`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    interface Wired {
                        fun describe(): String = "d"
                    }

                    enum class Tier(val rank: Int) : Wired {
                        BRONZE(1),
                        SILVER(2),
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "describe")
    }

    @Test
    fun `an enum implementing an abstract-only interface is accepted`() {
        // Only DEFAULTS have nowhere to live; a marker or abstract-only interface contributes
        // nothing an entry would have to carry.
        transpile(
            """
            interface Marker

            enum class Tier(val rank: Int) : Marker {
                BRONZE(1),
                SILVER(2),
            }
            """,
        )
    }
}
