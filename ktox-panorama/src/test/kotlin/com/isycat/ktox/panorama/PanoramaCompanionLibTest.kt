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
    fun `every ktox_ helper the JS backend emits is DEFINED in the runtime lib`() {
        // The emit-without-definition class of bug: the transpiler lowers a construct to a
        // `ktox_*` helper call, no resource defines the helper, and the FIRST use in a layout is a
        // ReferenceError at runtime (pocket2 KTOX-ISSUES: `count in 6..7` → undefined
        // ktox_rangeTo took down the whole inventory). This pins the contract: each name the
        // backend can emit must have a function definition in ktox_panorama.js, which is included
        // first in every layout. KtoxSequence/ktox_generateSequence live in ktox_sequence.js and
        // are deployed on use, so they are exempt here.
        val lib =
            KtoxPanoramaPlugin::class.java.classLoader
                .getResourceAsStream("ktox_panorama.js")!!
                .readBytes()
                .decodeToString()
        listOf("ktox_rangeTo", "ktox_rangeUntil", "ktox_rangeDownTo", "ktox_deepEquals").forEach { helper ->
            assertTrue(
                lib.contains("function $helper("),
                "$helper is emitted by the JS backend but not defined in ktox_panorama.js",
            )
        }
    }
}
