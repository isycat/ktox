package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * An uncaught Kotlin exception reaches the host with its message and its stack.
 *
 * A Kotlin exception is a lua TABLE (so a catch clause can match its type), and Lua 5.1's `debug.traceback` hands a
 * message that is no string back untouched. A host that reports an uncaught error through `debug.traceback` (ktox's
 * own wrapper of it maps the frames to Kotlin) therefore got the table: no message, no stack. pocket2's regression
 * check raised it when `error()` began throwing IllegalStateException. Executed under LuaJ with its debug library.
 */
class LuaUncaughtExceptionTracebackTest {
    @Test
    fun `an uncaught Kotlin exception's traceback carries its type, message and stack`() {
        val source =
            """
            fun boom(): Int = error("the reactor is on fire")

            fun probe(): Int = boom() + 1
            """.trimIndent()
        val dir = Files.createTempDirectory("ktox-lua-uncaught-traceback").toFile()
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(dir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
                dir.deleteRecursively()
            }
        val globals = JsePlatform.debugGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        // The host: calls into the module and reports an uncaught error through debug.traceback. A Lua 5.1 / LuaJIT
        // host's handler receives the error OBJECT; LuaJ's xpcall hands a handler only string messages, so the
        // object is passed to the handler here, as those hosts pass it.
        val report =
            globals
                .load(
                    "local ok, err = pcall(probe); local report = debug.traceback(err); " +
                        "return type(report) == 'string' and report or ('<' .. type(report) .. '>')",
                    "host.lua",
                ).call()
                .tojstring()
        assertTrue(report.contains("IllegalStateException: the reactor is on fire"), "the message:\n$report\n$lua")
        assertTrue(report.contains("stack traceback:"), "the stack:\n$report")
    }
}
