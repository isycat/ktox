package com.isycat.ktox.panorama

import kotlin.test.Test
import kotlin.test.assertTrue

/** The `ktox_panorama` runtime lib ships in THIS module's jar (it is Panorama tooling, not generic JS). */
class PanoramaCompanionLibTest {
    @Test
    fun `ktox_panorama resource exists on this module's classpath`() {
        val stream =
            KtoxPanoramaPlugin::class.java.classLoader.getResourceAsStream("ktox_panorama.js")
        assertTrue(stream != null, "ktox_panorama.js must ship in the ktox-panorama jar")
        stream.close()
    }

    @Test
    fun `the panorama half defines the panel helpers and nothing generic`() {
        // The generic half moved to ktox-js's ktox_lib.js, so a plain JS target has a runtime at
        // all. What is left here is what needs a PANEL: anything in this file that does not touch
        // one belongs in the other. The emitted-but-undefined invariant is checked across both
        // libraries by ktox-js's JsRuntimeCompletenessTest, which scans the emitters for the names
        // rather than listing them.
        val lib =
            KtoxPanoramaPlugin::class.java.classLoader
                .getResourceAsStream("ktox_panorama.js")!!
                .readBytes()
                .decodeToString()
        listOf("ktoxFindChild", "ktoxFindChildren", "ktoxGraftClass", "ktoxViewObjectProxy").forEach { helper ->
            assertTrue(
                lib.contains("function $helper("),
                "$helper needs a panel and must stay in ktox_panorama.js",
            )
        }
        listOf("ktox_rangeTo", "ktox_deepEquals", "ktox_getValue").forEach { helper ->
            assertTrue(
                !lib.contains("function $helper("),
                "$helper is plain JS and belongs in ktox-js's ktox_lib.js, not here",
            )
        }
    }
}
