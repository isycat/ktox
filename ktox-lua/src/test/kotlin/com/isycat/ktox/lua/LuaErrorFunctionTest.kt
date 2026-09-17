package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin's `error(...)` and `TODO(...)`, caught, EXECUTED under LuaJ.
 *
 * `error(message)` throws an IllegalStateException whose message is `message.toString()`. `TODO()` throws a
 * NotImplementedError, which is an Error and not an Exception, with the message "An operation is not implemented.",
 * and `TODO(reason)` appends the reason. A catch clause has to see those types and those messages.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaErrorFunctionTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-error-function").toFile()

    private object Jvm {
        fun typed(): String {
            try {
                error("boom")
            } catch (e: IllegalStateException) {
                return "caught " + e.message
            }
        }

        fun catchAll(): String {
            try {
                error("boom")
            } catch (e: Exception) {
                return "caught " + e.message
            }
        }

        fun lookup(
            m: Map<String, Int>,
            k: String,
        ): Int = m[k] ?: error("missing $k")

        fun elvis(): String {
            val m = mapOf("a" to 1)
            var seen = ""
            try {
                seen += lookup(m, "a")
                seen += lookup(m, "b")
            } catch (e: IllegalStateException) {
                return seen + " caught " + e.message
            }
            return seen
        }

        fun nonString(): String {
            try {
                error(42)
            } catch (e: IllegalStateException) {
                return "caught " + e.message
            }
        }

        fun todo(): String {
            try {
                TODO()
            } catch (e: NotImplementedError) {
                return "caught " + e.message
            }
        }

        fun todoReason(): String {
            try {
                TODO("later")
            } catch (e: Throwable) {
                return "caught " + e.message
            }
        }

        fun todoIsNoException(): String {
            try {
                try {
                    TODO()
                } catch (e: Exception) {
                    return "wrong " + e.message
                }
            } catch (e: Error) {
                return "error " + e.message
            }
        }
    }

    // Each case carries only its own declarations, so a shape one backend cannot build fails only its own case.
    private val sources =
        mapOf(
            "typed" to
                """
                fun typed(): String {
                    try {
                        error("boom")
                    } catch (e: IllegalStateException) {
                        return "caught " + e.message
                    }
                }
                """,
            "catchAll" to
                """
                fun catchAll(): String {
                    try {
                        error("boom")
                    } catch (e: Exception) {
                        return "caught " + e.message
                    }
                }
                """,
            "elvis" to
                """
                fun lookup(m: Map<String, Int>, k: String): Int = m[k] ?: error("missing ${'$'}k")

                fun elvis(): String {
                    val m = mapOf("a" to 1)
                    var seen = ""
                    try {
                        seen += lookup(m, "a")
                        seen += lookup(m, "b")
                    } catch (e: IllegalStateException) {
                        return seen + " caught " + e.message
                    }
                    return seen
                }
                """,
            "nonString" to
                """
                fun nonString(): String {
                    try {
                        error(42)
                    } catch (e: IllegalStateException) {
                        return "caught " + e.message
                    }
                }
                """,
            "todo" to
                """
                fun todo(): String {
                    try {
                        TODO()
                    } catch (e: NotImplementedError) {
                        return "caught " + e.message
                    }
                }
                """,
            "todoReason" to
                """
                fun todoReason(): String {
                    try {
                        TODO("later")
                    } catch (e: Throwable) {
                        return "caught " + e.message
                    }
                }
                """,
            "todoIsNoException" to
                """
                fun todoIsNoException(): String {
                    try {
                        try {
                            TODO()
                        } catch (e: Exception) {
                            return "wrong " + e.message
                        }
                    } catch (e: Error) {
                        return "error " + e.message
                    }
                }
                """,
        )

    private fun sourceFor(call: String): String =
        listOf(sources.getValue(call).trimIndent(), "fun probe(): String = $call()", "").joinToString("\n\n")

    private fun probe(call: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(sourceFor(call)) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message} // $lua" }
    }

    @Test
    fun `error is caught as an IllegalStateException`() {
        assertEquals(Jvm.typed(), probe("typed"))
    }

    @Test
    fun `error caught as an Exception carries its message alone`() {
        assertEquals(Jvm.catchAll(), probe("catchAll"))
    }

    @Test
    fun `error on the right of an elvis`() {
        assertEquals(Jvm.elvis(), probe("elvis"))
    }

    @Test
    fun `error with a non-string message`() {
        assertEquals(Jvm.nonString(), probe("nonString"))
    }

    @Test
    fun `TODO is caught as a NotImplementedError`() {
        assertEquals(Jvm.todo(), probe("todo"))
    }

    @Test
    fun `TODO with a reason`() {
        assertEquals(Jvm.todoReason(), probe("todoReason"))
    }

    @Test
    fun `TODO is an Error and not an Exception`() {
        assertEquals(Jvm.todoIsNoException(), probe("todoIsNoException"))
    }
}
