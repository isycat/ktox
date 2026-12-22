package com.isycat.ktox.panorama

import com.isycat.ktox.js.engine.V8Engine
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A `@PanoramaView object` IS the panel it binds: used as the Panel it is from outside itself - handed to code typed by
 * `Panel`, placed in a list of panels - every Panel member reaches the bound native panel, not only the object's own
 * declared members ([ktoxViewObjectProxy] forwarded those alone, and `Button.RemoveClass` was undefined: pocket2
 * SelectedUnitPanel.flickerIn). Executed on the V8 the build supplies, against the runtime a page loads.
 */
class ViewObjectProxyForwardsPanelMembersTest {
    private val tempDir: File = Files.createTempDirectory("ktox-panorama-proxy").toFile()

    private val engineDir: File by lazy {
        File(System.getProperty("ktox.v8.dir") ?: error("ktox.v8.dir is not set: run the tests through Gradle, which supplies V8"))
    }

    private val lib: String =
        KtoxPanoramaPlugin::class.java.classLoader
            .getResourceAsStream("ktox_panorama.js")!!
            .readBytes()
            .decodeToString()

    private fun run(body: String): String {
        val script =
            "\"use strict\";\n" +
                "var warnings = [];\n" +
                "var $ = { Msg: function (m) { warnings.push(m); }, GetContextPanel: function () { return null; } };\n" +
                lib + "\n" +
                body + "\n"
        val file = File(tempDir, "proxy.js").apply { writeText(script) }
        val result = V8Engine.run(engineDir, listOf(file.absolutePath))
        assertEquals(0, result.exitCode, "the harness itself failed:\n${result.output}")
        return result.output.trim()
    }

    @Test
    fun `a view object reaches every member of its bound panel`() {
        val output =
            run(
                """
                class Button__cls {
                    open() { return "opened:" + this.id; }
                    static bootstrap(panel) { ktoxGraftClass(Button__cls, panel); }
                }
                var panel = {
                    id: "Button",
                    classes: [],
                    RemoveClass: function (c) { this.classes.push("-" + c); },
                    AddClass: function (c) { this.classes.push("+" + c); },
                    style: { width: "1px" },
                    visible: true,
                };
                var Button = ktoxViewObjectProxy(Button__cls, "Button", ["open"], []);
                Button.bootstrap(panel);
                var other = { RemoveClass: function (c) { this.removed = c; } };
                [other, Button].forEach(function (p) { p.RemoveClass("X"); });
                Button.AddClass("y");
                Button.visible = false;
                console.log([
                    Button.open(),
                    panel.classes.join(","),
                    Button.style.width,
                    panel.visible,
                    "RemoveClass" in Button,
                    "nothing" in Button,
                    other.removed,
                    typeof Button.RemoveClass,
                ].join(" | "));
                """.trimIndent(),
            )
        assertEquals("opened:Button | -X,+y | 1px | false | true | false | X | function", output)
    }

    @Test
    fun `an unbound view object says so and answers nothing`() {
        val output =
            run(
                """
                class Other__cls { static bootstrap(panel) { ktoxGraftClass(Other__cls, panel); } }
                var Other = ktoxViewObjectProxy(Other__cls, "Other", [], []);
                var read = Other.RemoveClass;
                console.log(String(read) + " | " + warnings.length + " | " + (warnings[0] || "").indexOf("view object 'Other' touched"));
                """.trimIndent(),
            )
        assertEquals("undefined | 1 | 7", output)
    }

    @Test
    fun `a view object read as a value is the panel it binds`() {
        val output =
            run(
                """
                class Layer__cls {
                    open() { return "opened:" + this.id; }
                    static bootstrap(panel) { ktoxGraftClass(Layer__cls, panel); }
                }
                var first = { id: "Layer" };
                var second = { id: "Second" };
                var Layer = ktoxViewObjectProxy(Layer__cls, "Layer", ["open"], []);
                // Before any panel exists the value is the proxy, which binds on its first touch as it always did.
                var early = ktoxViewPanel(Layer);
                Layer.bootstrap(first);
                var value = ktoxViewPanel(Layer);
                // `bindTo` on a held value binds the object, as it did on the proxy.
                value.bootstrap(second);
                console.log([
                    early === Layer,
                    value === first,
                    value.open(),
                    ktoxViewPanel(Layer) === second,
                    Layer.open(),
                    Object.keys(first).indexOf("bootstrap"),
                ].join(" | "));
                """.trimIndent(),
            )
        assertEquals("true | true | opened:Layer | true | opened:Second | -1", output)
    }
}
