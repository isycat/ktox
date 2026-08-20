package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Set ITERATION ORDER is insertion order, the LinkedHashSet contract Kotlin's factories carry —
 * pinned because a todo entry claimed sets still iterated in hash order the way #274's maps did.
 * They never did: every set face lowers to an ARRAY-shaped table (factories, add, toSet,
 * plus/union), and arrays iterate 1..n. EXECUTED so the claim stays verified, with the expected
 * values from the real Kotlin stdlib.
 */
class LuaSetOrderRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-set-order").toFile()

    private fun probe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `every set face iterates in insertion order`() {
        val expected =
            setOf("b", "a", "c").joinToString(",") + "/" +
                mutableSetOf<String>().apply { add("b"); add("a"); add("c") }.joinToString(",") + "/" +
                listOf("b", "a", "c", "a").toSet().joinToString(",") + "/" +
                buildString { for (s in setOf("z", "y", "x")) append(s) }
        assertEquals(
            expected,
            probe(
                """
                fun probe(): String {
                    val lit = setOf("b", "a", "c").joinToString(",")
                    val mut = mutableSetOf<String>()
                    mut.add("b"); mut.add("a"); mut.add("c")
                    val conv = listOf("b", "a", "c", "a").toSet().joinToString(",")
                    var iter = ""
                    for (s in setOf("z", "y", "x")) iter += s
                    return lit + "/" + mut.joinToString(",") + "/" + conv + "/" + iter
                }
                """,
            ),
        )
    }
}
