package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `String + String` where an operand is a CHAINED stdlib call. The concat decision used to be
 * purely syntactic (literal, template, `.toString()`, String-typed name), so
 * `part.substring(0, 1).uppercase() + part.substring(1)` fell through to lua `+` — arithmetic
 * on strings, "attempt to perform arithmetic on a string value" at runtime (#154). The type
 * oracle now has the last word for every shape the syntactic cases cannot name.
 */
class StringConcatChainedCallTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-concat-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `chained stdlib calls and member calls concatenate instead of adding`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Holder {
                        fun label(): String = "held"
                    }

                    fun capitalize(part: String): String =
                        part.substring(0, 1).uppercase() + part.substring(1)

                    fun describe(h: Holder, n: Int): String = h.label() + n

                    fun total(a: Int, b: Int): Int = a + b
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        val capitalizeBody = lua.substringAfter("function capitalize").substringBefore("end")
        assertTrue(capitalizeBody.contains(".."), "chained stdlib operands must concat:\n$lua")
        assertFalse(
            Regex("""ktox_uppercase\([^)]*\)\s*\+""").containsMatchIn(lua),
            "a chained stdlib call must never be a lua addition operand:\n$lua",
        )
        val describeBody = lua.substringAfter("function describe").substringBefore("end")
        assertTrue(describeBody.contains(".."), "a String-returning member call must concat:\n$lua")
        // Arithmetic is untouched: only String-typed operands change operator.
        val totalBody = lua.substringAfter("function total").substringBefore("end")
        assertTrue(totalBody.contains("a + b"), "numeric addition must stay `+`:\n$lua")
    }
}
