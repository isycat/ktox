package com.isycat.ktox.js

import org.junit.Test
import java.io.File

class PanoramaDebugTest {
    @Test
    fun `transpile PanoramaPanel kt`() {
        val transpiler = KotlinToJsTranspiler(useV8 = true, envConfig = JsEnvConfig(
            printlnFunctionName = "$.Msg",
            printFunctionName = "$.Msg",
            useOptionalChaining = false,
        ))
        try {
            val src = File("../ktox-dota-lib/src/main/kotlin/com/isycat/ktox/dota/lib/panorama/PanoramaPanel.kt")
            val js = transpiler.transpile(src, allSourceFiles = listOf(src))
            println("=== PANORAMA OUTPUT ===")
            println(js)
            println("=== END ===")
        } finally {
            transpiler.close()
        }
    }
}
