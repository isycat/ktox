package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

/**
 * The enum shapes an entry-as-bare-value runtime cannot carry are rejected, not dropped.
 *
 * An entry has no table to hang anything on: it IS its first constructor value at runtime, which is
 * what crosses the wire. Every shape below used to emit clean output that answered a nil, or — worse
 * — quietly answered ANOTHER entry's value.
 */
class LuaEnumShapeRejectionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-enum-shape").toFile()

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

    @Test
    fun `a member function on an enum is rejected`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    enum class Tier(val rank: Int) {
                        BRONZE(1),
                        SILVER(2),
                        ;

                        fun double(): Int = rank * 2
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "double()")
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
}
