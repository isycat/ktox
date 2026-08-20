package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `mapOf(*pairs)` — the list-factory spread bug's map face. Lists got
 * listConstructorSpreadParts; maps spliced the ARRAY in as one entry, so the map held a single
 * garbage key (the array itself) and none of the intended ones. EXECUTED, with every expected
 * value produced by the real Kotlin stdlib in the test JVM.
 */
class LuaMapSpreadRuntimeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-map-spread").toFile()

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
    fun `a spread of pairs becomes the map's entries`() {
        assertEquals(
            mapOf(*arrayOf("a" to 1, "b" to 2)).let { "${it.size}:${it["a"]},${it["b"]}" },
            probe(
                """
                fun probe(): String {
                    val ps = arrayOf("a" to 1, "b" to 2)
                    val m: Map<String, Int> = mapOf(*ps)
                    return "${'$'}{m.size}:${'$'}{m["a"]},${'$'}{m["b"]}"
                }
                """,
            ),
        )
    }

    @Test
    fun `a spread between plain entries keeps insertion order`() {
        assertEquals(
            mapOf("z" to 0, *arrayOf("a" to 1, "b" to 2), "c" to 3).keys.joinToString(","),
            probe(
                """
                fun probe(): String {
                    val ps = arrayOf("a" to 1, "b" to 2)
                    return mapOf("z" to 0, *ps, "c" to 3).keys.joinToString(",")
                }
                """,
            ),
        )
    }

    @Test
    fun `a vararg pass-through builds the caller's entries`() {
        // The idiomatic shape the spread exists for: `fun make(vararg ps) = mapOf(*ps)`.
        assertEquals(
            "8",
            probe(
                """
                fun make(vararg ps: Pair<String, Int>): Map<String, Int> = mapOf(*ps)

                fun probe(): String = "${'$'}{make("x" to 7, "y" to 8)["y"]}"
                """,
            ),
        )
    }
}
