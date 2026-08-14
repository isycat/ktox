package com.isycat.ktox.panorama

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Grafting a view walks its whole prototype CHAIN, so a subclass that overrides a member meets the
 * base's copy of it one step later. That is overriding, not colliding.
 *
 * EXECUTED against node, because the failure is a message rather than an error: pocket2's console
 * carried five of these per shop card per repaint, and warnings nobody can act on are how the real
 * one goes unread.
 */
class GraftOverrideTest {
    private val tempDir: File = Files.createTempDirectory("ktox-panorama-graft").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private val lib: String =
        KtoxPanoramaPlugin::class.java.classLoader
            .getResourceAsStream("ktox_panorama.js")!!
            .readBytes()
            .decodeToString()

    /**
     * Runs [body] against the runtime lib and answers everything it warned, one per line, or null
     * where there is no node to run it with.
     */
    private fun warningsFrom(body: String): String? {
        if (!nodeOnPath) return null
        val script =
            "\"use strict\";\n" +
                "var warnings = [];\n" +
                "var $ = { Msg: function (m) { warnings.push(m); } };\n" +
                lib + "\n" +
                body + "\n" +
                "console.log(warnings.join(\"\\n\"));\n"
        val file = File(tempDir, "graft.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "the harness itself failed:\n$output")
        return output.trim()
    }

    @Test
    fun `an override in a subclass is not a collision`() {
        val warnings =
            warningsFrom(
                """
                class Base { __panoramaInit__() { return "base"; } onLoad() { return "base"; } }
                class Derived extends Base { __panoramaInit__() { return "derived"; } onLoad() { return "derived"; } }
                var panel = {};
                ktoxGraftClass(Derived, panel);
                if (panel.onLoad() !== "derived") throw new Error("the base won the graft");
                """.trimIndent(),
            )

        if (warnings == null) return
        assertEquals("", warnings, "an overridden member warned")
    }

    @Test
    fun `grafting the same class twice says nothing the second time`() {
        val warnings =
            warningsFrom(
                """
                class Base { onLoad() { return "base"; } }
                class Derived extends Base { onLoad() { return "derived"; } }
                var panel = {};
                ktoxGraftClass(Derived, panel);
                ktoxGraftClass(Derived, panel);
                """.trimIndent(),
            )

        if (warnings == null) return
        assertEquals("", warnings, "a re-bootstrap warned")
    }

    @Test
    fun `a member the panel itself owns is still named`() {
        val warnings =
            warningsFrom(
                """
                class View { visible() { return "view"; } }
                var panel = { visible: function () { return "panorama"; } };
                ktoxGraftClass(View, panel);
                if (panel.visible() !== "panorama") throw new Error("the graft overwrote a panel member");
                """.trimIndent(),
            )

        if (warnings == null) return
        assertEquals(
            "[ktox] View.visible collides with a member the panel already owns; " +
                "the view's own is unreachable — rename it",
            warnings,
        )
    }

    @Test
    fun `an accessor is compared without being read`() {
        // Reading `p[name]` to compare it ran the view's getter with the PROTOTYPE as `this`, which
        // for a getter over a field is either a throw or a lie about what it found.
        val warnings =
            warningsFrom(
                """
                class View {
                    get options() { if (!this.opts) throw new Error("read on the prototype"); return this.opts; }
                }
                var panel = {};
                ktoxGraftClass(View, panel);
                ktoxGraftClass(View, panel);
                """.trimIndent(),
            )

        if (warnings == null) return
        assertEquals("", warnings, "the accessor was read to compare it")
    }
}
