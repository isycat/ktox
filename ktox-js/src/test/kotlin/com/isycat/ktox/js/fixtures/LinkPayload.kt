package com.isycat.ktox.js.fixtures

/**
 * Test stand-in for a CLASSPATH-ONLY data class (a types-jar value shape, e.g. an engine-event
 * payload): it is compiled onto the test classpath but never part of the transpiled sources, so a
 * construction must lower to an object literal (see KtoxLoweringPass.EXTERNAL_DATA_LITERAL).
 */
data class LinkPayload(
    val link: String,
    val nav: Boolean,
    val shop: Int,
)
