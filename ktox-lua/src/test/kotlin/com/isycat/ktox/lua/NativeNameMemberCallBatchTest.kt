package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * pocket2 KTOX-ISSUES #111, shaped as the build runs it: the whole source set through the transpile
 * runner and the Lua emission step in one batch (a session's initial build is that pipeline), rather than
 * one file through the matrix harness, where it never reproduced.
 *
 * A top-level `@NativeName("Activate") fun activate()` made `GameMode.activate()`, a qualified call to a
 * MEMBER of an object in another file of the package, emit `GameMode.Activate()`: nil at runtime. Kotlin
 * resolves that call to the member, never to the top-level function.
 */
class NativeNameMemberCallBatchTest {
    private val root: File = Files.createTempDirectory("ktox-lua-nativename-batch").toFile()

    @AfterTest
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `a top-level rename leaves a same-named member call alone in a batch transpile`() {
        val src = File(root, "src/com/example").apply { mkdirs() }
        File(src, "GameMode.kt").writeText(
            """
            package com.example

            object GameMode {
                var activated: Boolean = false

                fun activate() {
                    activated = true
                }
            }
            """.trimIndent(),
        )
        File(src, "addon_game_mode.kt").writeText(
            """
            package com.example

            import com.isycat.ktox.annotations.NativeName

            @NativeName("Warm")
            fun warm() {
            }

            @NativeName("Activate")
            fun activate() {
                GameMode.activate()
            }

            fun main() {
                if (GameMode.activated) {
                    println("again")
                }
            }
            """.trimIndent(),
        )
        val out = File(root, "out")
        KotlinToLuaWatchSession(
            sourceDirs = listOf(File(root, "src")),
            rootNamespace = "",
            skipRequirePackages = emptySet(),
            outDir = out,
            scratchDir = File(root, "scratch"),
        ).use { it.initialBuild() }

        val entry = out.walkTopDown().first { it.name == "addon_game_mode.lua" }.readText()
        val gameMode = out.walkTopDown().first { it.name == "GameMode.lua" }.readText()
        assertContains(entry, "GameMode.activate()", message = "#111: the member call keeps its source name:\n$entry")
        assertFalse(Regex("""GameMode[.:]Activate\(""").containsMatchIn(entry), "#111: the top-level rename hijacked the member call:\n$entry")

        val globals = JsePlatform.standardGlobals()
        globals.load(File(out, "ktox-lib.lua").readText(), "ktox-lib.lua").call()
        globals.load("require = function() end; ktox_require = function() end", "stub.lua").call()
        globals.load(gameMode, "@GameMode.lua").call()
        globals.load(entry, "@addon_game_mode.lua").call()
        globals.load("Activate()", "@activate.lua").call()
        assertEquals("true", globals.load("return tostring(GameMode.activated)", "@probe.lua").call().tojstring(), "$gameMode\n$entry")
    }
}
