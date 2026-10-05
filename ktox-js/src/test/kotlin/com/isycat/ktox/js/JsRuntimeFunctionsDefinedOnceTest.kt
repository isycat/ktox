package com.isycat.ktox.js

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Each JS runtime file defines each top-level function ONCE: a second declaration of a name replaces the first silently
 * (the lua runtime shipped exactly that for `ktox_maxOf`; see LuaRuntimeFunctionsDefinedOnceTest).
 */
class JsRuntimeFunctionsDefinedOnceTest {
    private val definition = Regex("""^(?:function\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*\(|(?:var|let|const)\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*=\s*function\b)""")

    @Test
    fun `every JS runtime file defines each top-level function once`() {
        val files = listOf("ktox_lib.js" to KtoxJsRuntime.libFile) + KotlinToJsTranspiler.runtimeLibraryFiles.toList()
        for ((resource, text) in files) {
            val names = text.lines().mapNotNull { line -> definition.find(line)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } } }
            val twice = names.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.sorted()
            assertEquals(emptyList(), twice, "$resource defines these more than once, and the last definition wins")
        }
    }
}
