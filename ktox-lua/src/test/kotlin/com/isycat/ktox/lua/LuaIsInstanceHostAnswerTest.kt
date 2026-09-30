package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * `ktox_isinstance` on an instance the HOST made - a Dota lua modifier, whose metatable is the engine's dispatch and
 * shows the lua class to no rawget walk - asks the instance through that dispatch, ONCE per host metatable and
 * class asked. pocket2 asks its passives (engine-made modifier instances) capability questions such as
 * `passiveOf(u) is PiercesPassives` hundreds of times per AI decision, most answering false, and each answer cost
 * two pcalls of two fresh closures (~700 pcalls per decision). The answer is the class's, shared by every instance
 * the host makes from it, and does not change once the class is loaded.
 */
class LuaIsInstanceHostAnswerTest {
    private fun probe(script: String): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        return globals.load(script, "probe.lua").call().tojstring()
    }

    /** A host class and two of its instances, dispatched through an `__index` FUNCTION that counts its reads. */
    private val host =
        """
        Pierces = { __ktox_class_name = "Pierces" }
        Scales = { __ktox_class_name = "Scales" }
        Passive = { __ktox_class_name = "Passive", __ktox_interfaces = { "Pierces" } }
        reads = 0
        local dispatch = { __index = function(_, key) reads = reads + 1; return Passive[key] end }
        local first = setmetatable({}, dispatch)
        local second = setmetatable({}, dispatch)
        """.trimIndent()

    @Test
    fun `a host instance answers through its dispatch once per class asked`() {
        val out =
            probe(
                host + "\n" +
                    """
                    local a = ktox_isinstance(first, Pierces)
                    local b = ktox_isinstance(first, Scales)
                    local afterFirst = reads
                    for _ = 1, 100 do
                        ktox_isinstance(first, Pierces)
                        ktox_isinstance(second, Scales)
                        ktox_isinstance(second, Pierces)
                    end
                    return tostring(a) .. "/" .. tostring(b) .. "/" .. afterFirst .. "/" .. reads
                    """.trimIndent(),
            )
        // Two reads (interfaces, class name) for each of the two classes asked, and none for the 300 later asks.
        assertEquals("true/false/4/4", out)
    }

    @Test
    fun `a plain table and a ktox instance are answered as before`() {
        val out =
            probe(
                """
                Animal = {}
                Animal.__index = Animal
                Animal.__ktox_class_name = "Animal"
                Dog = setmetatable({}, { __index = Animal })
                Dog.__index = Dog
                Dog.__ktox_class_name = "Dog"
                local d = setmetatable({}, Dog)
                return tostring(ktox_isinstance(d, Animal)) .. "/" .. tostring(ktox_isinstance({}, Animal)) .. "/" ..
                    tostring(ktox_isinstance(d, Dog)) .. "/" .. tostring(ktox_isinstance(5, Animal))
                """.trimIndent(),
            )
        assertEquals("true/false/true/false", out)
    }
}
