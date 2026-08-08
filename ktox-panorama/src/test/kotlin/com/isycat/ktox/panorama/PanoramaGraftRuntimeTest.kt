package com.isycat.ktox.panorama

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Runtime contract of the class-view graft in ktox_panorama.js (pocket2 KTOX-ISSUES #231 item 2):
 *
 *  - `ktoxGraftView(cls, panel)` — the lowering target of the typed Kotlin surface
 *    `graft(View::class, panel)` — delegates to the class's emitted `static graft` and returns
 *    its result (the panel, now the view). Null-safe: a null panel grafts nothing.
 *  - The singleton object proxy ([ktoxViewObjectProxy]) exposes the same `graft`, delegating to
 *    the impl class and re-pointing the proxy's panel cache at the grafted panel — so
 *    `graft(ObjectView::class, panel)` (whose class literal lowers to the PROXY global) works
 *    instead of dying on an undefined member.
 */
class PanoramaGraftRuntimeTest {
    /** The REAL runtime lib from this module's resources — the artifact under test. */
    private fun panoramaRuntimeLib(): String =
        checkNotNull(KtoxPanoramaPlugin::class.java.classLoader.getResource("ktox_panorama.js")) {
            "ktox_panorama.js must ship in the ktox-panorama jar"
        }.readText()

    private fun runNodeScript(script: String) {
        val tempDir = Files.createTempDirectory("ktox-panorama-graft-runtime-test").toFile()
        try {
            val scriptFile = File(tempDir, "runtime-check.js").apply { writeText(script) }
            val process =
                ProcessBuilder("node", scriptFile.absolutePath)
                    .redirectErrorStream(true)
                    .start()
            val output = process.inputStream.bufferedReader().readText()
            assertEquals(0, process.waitFor(), "Node.js script execution failed:\n$output")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `ktoxGraftView delegates to the class graft and is null-safe`() {
        runNodeScript(
            """
            "use strict";
            const assert = require("node:assert/strict");

            global.${'$'} = {
                GetContextPanel: function() { return null; },
                Msg: function() {},
            };

            ${panoramaRuntimeLib()}

            var grafts = [];
            var CardView = class CardView {
                static graft(panel) {
                    if (panel == null) return null;
                    grafts.push(panel);
                    return panel;
                }
            };

            var panel = { id: "ShopItem1" };
            assert.equal(ktoxGraftView(CardView, panel), panel);
            assert.deepEqual(grafts, [panel]);

            // Null panel: nothing grafted, null back.
            assert.equal(ktoxGraftView(CardView, null), null);
            assert.deepEqual(grafts, [panel]);
            """.trimIndent(),
        )
    }

    @Test
    fun `view object proxy graft rebinds the proxy cache`() {
        runNodeScript(
            """
            "use strict";
            const assert = require("node:assert/strict");

            global.${'$'} = {
                GetContextPanel: function() { return null; },
                Msg: function() {},
            };

            ${panoramaRuntimeLib()}

            var Impl = class Impl {
                static bootstrap(panel) {}
                static graft(panel) {
                    if (panel == null) return null;
                    Impl.grafted.push(panel);
                    return panel;
                }
            };
            Impl.grafted = [];

            var View = ktoxViewObjectProxy(Impl, "View", ["poke"], []);
            var a = { id: "A", poke: function() { return "a"; } };
            var b = { id: "B", poke: function() { return "b"; } };

            // Graft binds the proxy to the grafted panel — forwarding follows it.
            assert.equal(View.graft(a), a);
            assert.equal(View.__ktoxPanelCache, a);
            assert.equal(View.poke(), "a");
            assert.deepEqual(Impl.grafted, [a]);

            // Re-graft onto another panel re-points the cache.
            assert.equal(View.graft(b), b);
            assert.equal(View.__ktoxPanelCache, b);
            assert.equal(View.poke(), "b");

            // A null graft binds nothing and leaves the cache alone.
            assert.equal(View.graft(null), null);
            assert.equal(View.__ktoxPanelCache, b);
            """.trimIndent(),
        )
    }
}
