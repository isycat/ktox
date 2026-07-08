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
}
