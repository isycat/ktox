package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The throw an else-less `when` EXPRESSION makes when nothing matches, EXECUTED under LuaJ.
 *
 * Kotlin raises NoWhenBranchMatchedException there, which is a RuntimeException — so a clause naming RuntimeException
 * takes it, and so does one naming Exception. This backend raised a plain STRING error instead
 * (`error("NoWhenBranchMatched")`), and `ktox_exception_matches` answers false for a non-table error unless the
 * clause names Exception or Throwable. So a RuntimeException clause did NOT take it and a later Exception clause did:
 * not a crash, a WRONG BRANCH, which is the shape that goes unnoticed.
 *
 * lua types every other throw it makes — `throw IllegalStateException(m)` becomes a ktox_exception value carrying its
 * supertype chain, and the precondition family does the same. This one throw the emitter spells itself was the
 * exception to that, in both senses.
 *
 * The out-of-vocabulary value is handed to the emitted function FROM LUA, which is the case the fallback exists for:
 * lua is untyped, so an addon calls the emitted function with whatever it holds, and Kotlin's compile-time
 * exhaustiveness says nothing about that call.
 */
class LuaWhenFallbackTypeTest {
    private fun transpile(source: String): String {
        val tempDir = Files.createTempDirectory("ktox-lua-when-fallback").toFile()
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
            tempDir.deleteRecursively()
        }
    }

    /** Loads the emitted chunk under LuaJ and answers `tostring(expr)`. */
    private fun eval(
        lua: String,
        expr: String,
    ): String {
        val globals = JsePlatform.standardGlobals()
        for (name in listOf("/ktox-lib.lua", "/ktox_math.lua")) {
            val lib = checkNotNull(javaClass.getResource(name)) { "$name not on classpath" }
            globals.load(lib.readText(), name).call()
        }
        globals.load("require = function() end", "stub.lua").call()
        globals.load(lua, "Test.lua").call()
        return globals.load("return tostring($expr)", "probe.lua").call().tojstring()
    }

    @Test
    fun `an unmatched when is caught as the RuntimeException Kotlin throws`() {
        val lua =
            transpile(
                """
                enum class Code {
                    ALPHA,
                    BETA,
                }

                fun pick(c: Code): Int =
                    when (c) {
                        Code.ALPHA -> 1
                        Code.BETA -> 2
                    }
                """,
            )
        // `pick` is called with a value outside its vocabulary, the way an untyped caller can, and the result is
        // reported by the same type-matching the emitter writes for a Kotlin catch clause.
        val caught =
            """
            (function()
              local ok, err = pcall(function() return pick("GAMMA") end)
              if ok then return "no throw" end
              if ktox_exception_matches(err, "RuntimeException") then return "RuntimeException" end
              if ktox_exception_matches(err, "Exception") then return "Exception" end
              return "unmatched"
            end)()
            """.trimIndent()
        assertEquals("RuntimeException", eval(lua, caught), "the fallback's throw under LuaJ:\n$lua")
    }
}
