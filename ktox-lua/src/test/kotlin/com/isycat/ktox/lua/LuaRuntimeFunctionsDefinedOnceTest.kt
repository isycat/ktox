package com.isycat.ktox.lua

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Each lua runtime file defines each global function ONCE. A second definition of a name replaces the first silently:
 * 429824b0 added kotlin.comparisons' `ktox_maxOf(...)` over Comparables after the collection's `ktox_maxOf(t, selector)`,
 * and every `xs.maxOf { }` compared the list with its selector at runtime from then on.
 */
class LuaRuntimeFunctionsDefinedOnceTest {
    private val definition = Regex("""^(?:function\s+([A-Za-z_][A-Za-z0-9_.:]*)\s*\(|([A-Za-z_][A-Za-z0-9_]*)\s*=\s*function\b)""")

    @Test
    fun `every lua runtime file defines each global function once`() {
        val library = KotlinToLuaTranspiler.runtimeLibraryModules.keys.map { "/$it.lua" }
        for (resource in listOf("/ktox-lib.lua", "/ktox_math.lua", "/ktox_datetime.lua", "/ktox_random.lua", "/ktox_time.lua", "/ktox_uuid.lua") + library) {
            val text = checkNotNull(javaClass.getResource(resource)) { "$resource not on classpath" }.readText()
            val names = text.lines().mapNotNull { line -> definition.find(line)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } } }
            val twice = names.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.sorted()
            assertEquals(emptyList(), twice, "$resource defines these more than once, and the last definition wins")
        }
    }
}
