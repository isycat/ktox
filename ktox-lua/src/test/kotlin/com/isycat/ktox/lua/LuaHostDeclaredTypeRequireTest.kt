package com.isycat.ktox.lua

import hostbindings.HostFacing
import org.luaj.vm2.Globals
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A type the HOST declares has no module of ours to require, EXECUTED under LuaJ.
 *
 * An import becomes a `ktox_require` of the module that declares the type, and a `@NativeName` binding is declared by
 * nothing ktox emits: the require named a file no VM has, so it threw and the whole file failed to load — every use
 * of the binding in it already correct. ktox's own bindings hid this behind the `com.isycat.ktox.` prefix the require
 * filter skips; a consumer declares its bindings in its own package ([HostFacing]), where nothing skipped them.
 */
class LuaHostDeclaredTypeRequireTest {
    /** The globals the host defines for [HostFacing]'s entries — the numbers a value of one IS. */
    private val hostGlobals = "HOST_FACING_NORTH = 0 HOST_FACING_SOUTH = 1"

    private fun transpile(source: String): String {
        val dir = Files.createTempDirectory("ktox-lua-host-require").toFile()
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(dir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
            dir.deleteRecursively()
        }
    }

    /**
     * Loads the emitted lua with EVERY `ktox_require` it wrote left in place — a require of a module no VM has is the
     * defect. Only the `require("ktox-lib")` line is dropped, which this harness loads itself.
     */
    private fun load(lua: String): Globals {
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        globals.load(hostGlobals, "host.lua").call()
        val body = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n")
        globals.load(body, "Test.lua").call()
        return globals
    }

    @Test
    fun `a file importing a host-declared type loads, and the binding is the host's value`() {
        val lua =
            transpile(
                """
                import hostbindings.HostFacing

                fun probe(): String {
                    val facing = HostFacing.SOUTH
                    return if (facing == HostFacing.NORTH) "north" else "not north"
                }
                """,
            )
        val globals = load(lua)
        assertEquals(
            if (HostFacing.SOUTH == HostFacing.NORTH) "north" else "not north",
            globals.get("probe").call().tojstring(),
            "emitted lua:\n$lua",
        )
    }
}
