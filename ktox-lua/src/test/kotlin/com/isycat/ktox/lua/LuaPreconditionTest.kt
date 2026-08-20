package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin's precondition family under lua, EXECUTED. None of the four was lowered:
 * `check(cond) { msg }` was a bare call of a nil global (KTOX-ISSUES #284, green build), and
 * `require(x > 0)` hit lua's module LOADER — a SATISFIED requirement aborted the caller with
 * "string expected, got boolean". Now: check/checkNotNull/requireNotNull are lib globals,
 * `require` renames to ktox_require_that, all four throw the Kotlin exception TYPE with the
 * Kotlin default message, the NotNull twins return the value, and the message lambda runs only
 * on failure.
 */
class LuaPreconditionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-precondition").toFile()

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
    fun `satisfied preconditions pass and the NotNull twins return the value`() {
        assertEquals(
            "7/ok",
            probe(
                """
                fun probe(): String {
                    require(3 > 0)
                    check(listOf(1).isNotEmpty())
                    val v: Int? = 7
                    val got = requireNotNull(v)
                    checkNotNull(v) { "never built" }
                    return "${'$'}got/ok"
                }
                """,
            ),
        )
    }

    @Test
    fun `failures throw the Kotlin type with the Kotlin message`() {
        assertEquals(
            "IllegalArgumentException:Failed requirement./IllegalStateException:too many",
            probe(
                """
                fun face(block: () -> Unit): String =
                    try {
                        block()
                        "no throw"
                    } catch (e: IllegalArgumentException) {
                        "IllegalArgumentException:${'$'}{e.message}"
                    } catch (e: IllegalStateException) {
                        "IllegalStateException:${'$'}{e.message}"
                    }

                fun probe(): String {
                    val a = face { require(1 > 2) }
                    val b = face { check(false) { "too " + "many" } }
                    return a + "/" + b
                }
                """,
            ),
        )
    }

    @Test
    fun `the message lambda runs only on failure`() {
        assertEquals(
            "0/Required value was null.",
            probe(
                """
                var built = 0

                fun expensive(): String {
                    built += 1
                    return "gone"
                }

                fun probe(): String {
                    check(true) { expensive() }
                    require(1 < 2) { expensive() }
                    val caught =
                        try {
                            val missing: Int? = null
                            requireNotNull(missing)
                            "no throw"
                        } catch (e: IllegalArgumentException) {
                            e.message ?: "no message"
                        }
                    return "${'$'}built/${'$'}caught"
                }
                """,
            ),
        )
    }

    @Test
    fun `a failing check message lambda is evaluated`() {
        assertEquals(
            "built:1",
            probe(
                """
                var built = 0

                fun probe(): String =
                    try {
                        check(false) {
                            built += 1
                            "boom ${'$'}built"
                        }
                        "no throw"
                    } catch (e: IllegalStateException) {
                        "built:${'$'}built"
                    }
                """,
            ),
        )
    }
}
