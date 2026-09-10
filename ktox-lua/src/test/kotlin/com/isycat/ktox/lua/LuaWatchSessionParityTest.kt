package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * The `dev` watch session's initial build must emit what the full build emits. Its companion-lib
 * scan constructed a throwaway transpiler per file UNDER the transpiler classloader, which lowers the
 * tree — alone, with no other file in view — and marks it lowered. The parser hands back the same
 * memoized tree to the real transpile, which then skips lowering: every extension declared over a
 * receiver from another file came out as a colon method nobody calls, and its callers refused.
 */
class LuaWatchSessionParityTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("ktox-lua-watch-parity").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `the initial build lowers every file with the whole program in view`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        File(src, "Pure.kt").writeText("interface PureUnit\n")
        File(src, "Mend.kt").writeText(
            """
            fun PureUnit.mend(amount: Int): Int = amount + 1

            val PureUnit.tag: String get() = "unit"
            """.trimIndent(),
        )
        File(src, "Use.kt").writeText(
            """
            fun probe(unit: PureUnit): String = unit.tag + ":" + unit.mend(3)
            """.trimIndent(),
        )
        val out = File(tempDir, "out")
        KotlinToLuaWatchSession(
            sourceDirs = listOf(src),
            rootNamespace = "",
            skipRequirePackages = emptySet(),
            outDir = out,
            copyKtoxLib = true,
            detailedPerformanceLogging = false,
        ).use { it.initialBuild() }

        val mend = File(out, "Mend.lua").readText()
        val use = File(out, "Use.lua").readText()
        val diagnostics = "Mend.lua:\n$mend\nUse.lua:\n$use"
        assertContains(mend, "function PureUnit_mend(self, amount)", message = diagnostics)
        assertFalse(mend.contains("function PureUnit:mend"), diagnostics)
        assertContains(use, "PureUnit_mend(unit, 3)", message = diagnostics)

        val globals = JsePlatform.standardGlobals()
        globals.load(File(out, "ktox-lib.lua").readText(), "ktox-lib.lua").call()
        globals.load("require = function() end; ktox_require = function() end", "stub.lua").call()
        for (name in listOf("Pure", "Mend", "Use")) {
            globals.load(File(out, "$name.lua").readText(), "@$name.lua").call()
        }
        assertEquals("unit:4", globals.get("probe").call(globals.get("PureUnit")).tojstring(), diagnostics)
    }

    /**
     * A local project dependency's SOURCES are the full build's resolution context: parsed beside
     * the module and never emitted. The session took none, so a shared module's value class was
     * a name the frontend could not resolve and its construction emitted a call to a nil global.
     */
    @Test
    fun `resolution sources shape the output and emit nothing`() {
        val src = File(tempDir, "src").apply { mkdirs() }
        val shared = File(tempDir, "shared").apply { mkdirs() }
        File(shared, "Slots.kt").writeText(
            """
            @JvmInline
            value class MoveSlot(
                val index: Int,
            )
            """.trimIndent(),
        )
        File(src, "Use.kt").writeText(
            """
            fun bump(slot: MoveSlot): Int = slot.index + 1

            fun probe(): Int = bump(MoveSlot(4))
            """.trimIndent(),
        )
        val out = File(tempDir, "out")
        KotlinToLuaWatchSession(
            sourceDirs = listOf(src),
            rootNamespace = "",
            skipRequirePackages = emptySet(),
            outDir = out,
            copyKtoxLib = true,
            detailedPerformanceLogging = false,
            resolutionSourceDirs = listOf(shared),
        ).use { it.initialBuild() }

        val use = File(out, "Use.lua").readText()
        assertFalse(File(out, "Slots.lua").exists(), "a resolution source emits nothing:\n$use")
        assertContains(use, "return slot + 1", message = "the value class erases to its value:\n$use")
        assertContains(use, "bump(4)", message = "its construction is the value itself:\n$use")
        val globals = JsePlatform.standardGlobals()
        globals.load(File(out, "ktox-lib.lua").readText(), "ktox-lib.lua").call()
        globals.load("require = function() end; ktox_require = function() end", "stub.lua").call()
        globals.load(use, "@Use.lua").call()
        assertEquals(5, globals.get("probe").call().toint(), use)
    }
}
