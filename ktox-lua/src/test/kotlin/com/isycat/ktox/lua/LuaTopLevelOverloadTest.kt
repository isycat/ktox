package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * TOP-LEVEL same-name overloads disambiguated by @NativeName: the DECLARATIONS emit under their
 * native names and every CALL routes to the overload the frontend resolved — a param-object DSL
 * (`objective(spec)` / `objective(id, spec)` beside the full form) depends on it.
 */
class LuaTopLevelOverloadTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-toplevel-overload").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `top-level overloads route by resolved signature via NativeName`() {
        val file = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import com.isycat.ktox.annotations.NativeName

                class Spec(val n: Int)

                fun mk(n: Int): Spec = Spec(n)

                fun objective(id: String, kind: String, target: Int = 1): String = id + kind + target

                @NativeName("objective_spec")
                fun objective(spec: Spec): String = "s" + spec.n

                @NativeName("objective_id_spec")
                fun objective(id: String, spec: Spec): String = id + spec.n

                fun test(): String {
                    return objective("a", "k") + objective(mk(2)) + objective("b", mk(3))
                }
                """.trimIndent(),
            )
        }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file)).lines()
            .joinToString("\n") { it.trim() }
        assertTrue("function objective_spec(" in lua, "spec overload must DECLARE under its native name:\n$lua")
        assertTrue("function objective_id_spec(" in lua, "id+spec overload must DECLARE under its native name:\n$lua")
        assertTrue("objective_spec(mk(2))" in lua, "spec call must route to the native name:\n$lua")
        assertTrue("objective_id_spec(\"b\", mk(3))" in lua, "id+spec call must route to the native name:\n$lua")
        assertTrue("objective(\"a\", \"k\", nil)" in lua, "the plain form keeps its own name (trailing defaults pad nil):\n$lua")
    }
}
