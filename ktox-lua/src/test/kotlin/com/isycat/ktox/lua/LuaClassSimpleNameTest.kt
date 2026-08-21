package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `this::class.simpleName` answers the RUNTIME class name, subclass included. The read lowers to
 * the instance's `__ktox_class_name` field through its metatable chain, and only engine-bound
 * (@Dota2Class) classes used to carry it — a plain class answered nil, so the same Kotlin worked in
 * one module and threw in the next. EXECUTED.
 */
class LuaClassSimpleNameTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-class-simplename").toFile()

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
    fun `a plain class and its subclass each answer their own name`() {
        assertEquals(
            "Move/furycutter",
            probe(
                """
                open class Move {
                    fun id(): String = this::class.simpleName!!
                }

                class furycutter : Move()

                fun probe(): String = Move().id() + "/" + furycutter().id()
                """,
            ),
        )
    }
}
