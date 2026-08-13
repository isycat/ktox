package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A bare `::name` binds to the declaration it is WRITTEN IN, even when another one shares the name.
 *
 * EXECUTED, because the broken emission is a well-formed call to a real function: `::onStateChange`
 * inside one object emitted the OTHER object's `onStateChange`, which took the argument, returned,
 * and did nothing. Nothing raises, nothing is undefined — the wrong function simply runs.
 */
class LuaCallableReferenceScopeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-ref-scope").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    /** Loads [lua] and answers `probe()`. */
    private fun probe(lua: String): String {
        val globals = JsePlatform.standardGlobals()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `an object's own member wins over another object's member of the same name`() {
        val lua =
            transpile(
                """
                fun register(listener: (String) -> String): (String) -> String = listener

                object Machine {
                    fun handle(event: String): String = "machine:${'$'}event"
                }

                object Mode {
                    fun handle(event: String): String = "mode:${'$'}event"

                    fun boot(): String = register(::handle)("go")
                }

                fun probe(): String = Mode.boot()
                """,
            )

        assertEquals("mode:go", probe(lua), "the reference bound to the wrong object's member:\n$lua")
    }

    @Test
    fun `a class member reference beats a same-named member on another class`() {
        val lua =
            transpile(
                """
                fun register(listener: (String) -> String): (String) -> String = listener

                class Other {
                    fun handle(event: String): String = "other:${'$'}event"
                }

                class Owner {
                    fun handle(event: String): String = "owner:${'$'}event"

                    fun boot(): String = register(::handle)("go")
                }

                fun probe(): String = Owner().boot()
                """,
            )

        assertEquals("owner:go", probe(lua), "the reference bound to the wrong class's member:\n$lua")
    }

    @Test
    fun `a top-level function of the same name does not capture an object's reference`() {
        val lua =
            transpile(
                """
                fun register(listener: (String) -> String): (String) -> String = listener

                fun handle(event: String): String = "top:${'$'}event"

                object Mode {
                    fun handle(event: String): String = "mode:${'$'}event"

                    fun boot(): String = register(::handle)("go")
                }

                fun probe(): String = Mode.boot()
                """,
            )

        assertEquals("mode:go", probe(lua), "the object's own member lost to the top-level one:\n$lua")
    }
}
