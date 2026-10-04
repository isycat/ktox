package com.isycat.ktox.lua

import com.isycat.ktox.core.KotlinMetadata
import org.luaj.vm2.lib.jse.JsePlatform
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What ktox-lib.lua's own throws carry is each type's supertype chain as core keeps it
 * ([KotlinMetadata.EXCEPTION_SUPERTYPES]): a NumberFormatException a failed parse throws is an IllegalArgumentException,
 * so a clause naming that takes it. Every throw used to carry the RuntimeException chain, whatever its type; the
 * runtime's table of the other chains is held to core's here, entry for entry, so neither drifts from the other.
 */
class LuaRuntimeThrowChainTest {
    @Test
    fun `each exception the lua runtime throws carries the supertype chain core keeps for its type`() {
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        for ((type, chain) in KotlinMetadata.EXCEPTION_SUPERTYPES) {
            val carried =
                globals
                    .load(
                        "local ok, e = pcall(ktox_throw, '$type', 'm'); local names = {}; " +
                            "for k in pairs(e.__supertypes) do names[#names + 1] = k end; table.sort(names); " +
                            "return e.__ktox_exception .. ':' .. table.concat(names, ',')",
                        "throw.lua",
                    ).call()
                    .tojstring()
            assertEquals("$type:${chain.sorted().joinToString(",")}", carried, "what ktox_throw('$type') carries")
        }
    }
}
