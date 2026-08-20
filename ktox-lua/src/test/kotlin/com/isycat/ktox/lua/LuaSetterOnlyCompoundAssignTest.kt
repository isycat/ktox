package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Compound assignment on a property with a custom SETTER and the DEFAULT getter: the write must
 * go through the setter (the side effect is the point of declaring one) while the READ is the
 * backing FIELD. The bare-member path rendered the read as a CALL named the raw property —
 * `self:pointsAvailable()` against a stored number — which the live engine reported as
 * "attempt to call method 'pointsAvailable' (a number value)" the first time a player spent an
 * upgrade point. EXECUTED, both placements.
 */
class LuaSetterOnlyCompoundAssignTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-setter-only-compound").toFile()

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
    fun `a bare member compound write reads the field and runs the setter`() {
        assertEquals(
            "4/2",
            probe(
                """
                class Graph {
                    var writes: Int = 0

                    var points: Int = 0
                        set(value) {
                            field = value
                            writes += 1
                        }

                    fun spend() {
                        points -= 1
                    }
                }

                fun probe(): String {
                    val g = Graph()
                    g.points = 5
                    g.spend()
                    return "${'$'}{g.points}/${'$'}{g.writes}"
                }
                """,
            ),
        )
    }

    @Test
    fun `a top-level setter-only var rejects the build`() {
        // The emission has no sound shape for it yet: the setter function is never generated, so
        // every write is a nil call and the setter's side effect silently vanishes. Loud until
        // the top-level leg exists (`field` -> bare module binding, recursion-safe field write).
        val transpiler = KotlinToLuaTranspiler()
        val failure =
            kotlin.test.assertFailsWith<com.isycat.ktox.core.KtoxUnsupportedException> {
                try {
                    val file =
                        File(tempDir, "Top.kt").apply {
                            writeText(
                                """
                                var sets = 0

                                var total: Int = 0
                                    set(value) {
                                        field = value
                                        sets += 1
                                    }

                                fun probe(): String = "${'$'}total"
                                """.trimIndent(),
                            )
                        }
                    transpiler.transpile(file, allSourceFiles = listOf(file))
                } finally {
                    transpiler.close()
                }
            }
        kotlin.test.assertContains(failure.message ?: "", "custom setter")
    }
}
