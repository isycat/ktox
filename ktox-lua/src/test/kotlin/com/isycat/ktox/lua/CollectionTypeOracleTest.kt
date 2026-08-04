package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Collection ops on a GETTER-BACKED member — `val mine: List<X> get() = …`.
 *
 * It has no initializer for the property walks to read, and by the time a consumer asks it is a
 * `getMine()` call no source function answers, so its type was unknown and `mine + theirs`
 * lowered to lua ARITHMETIC on two tables: "attempt to perform arithmetic on a table value",
 * thrown inside a live battle's resolution, which then never resolved. Same family as #200/#202
 * (the untypeable receiver), and the same class of silent wrong as `remove` scanning a map for a
 * value or an append nesting a list inside itself.
 */
class CollectionTypeOracleTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-collection-oracle-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `getter-backed collection members lower to collection ops`() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    class Battle {
                        private val actives: MutableMap<Int, String> = mutableMapOf()
                        private fun onField(m: Map<Int, String>): List<String> = m.values.toList()
                        private val mine: List<String> get() = onField(actives)
                        private val theirs: List<String> get() = onField(actives)

                        fun bare(): List<String> = mine + theirs
                        fun qualified(): List<String> = this.mine + this.theirs
                        fun counted(a: Int, b: Int): Int = a + b
                    }
                    """.trimIndent(),
                )
            }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        listOf("bare", "qualified").forEach { fn ->
            val body = lua.substringAfter("function Battle:$fn").substringBefore("end")
            assertTrue(body.contains("ktox_plus("), "$fn must concat two lists:\n$lua")
        }
        assertFalse(
            Regex("""getMine\(\)\s*\+""").containsMatchIn(lua),
            "a list operand must never be a lua addition operand:\n$lua",
        )
        // Arithmetic is untouched — only collection-typed operands change lowering.
        val counted = lua.substringAfter("function Battle:counted").substringBefore("end")
        assertTrue(counted.contains("a + b"), "numeric addition must stay `+`:\n$lua")
    }
}
