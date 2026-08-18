package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * ktox_random.lua must SEED math.random at load. Bare Lua 5.1 never seeds — every fresh VM (a
 * Dota match is one) replayed the identical sequence, so the first shop roll of every game was
 * the same five cards. Kotlin's Random.Default is entropy-seeded; the runtime has to be too.
 */
class LuaRandomSeedingTest {
    private val runtime =
        checkNotNull(javaClass.getResource("/ktox_random.lua")) { "/ktox_random.lua not on classpath" }
            .readText()

    /** Loads the runtime with a stubbed clock and a capturing math.randomseed; answers the seed. */
    private fun seedCapturedAt(fakeTime: Long): Double? {
        val globals = JsePlatform.standardGlobals()
        globals
            .load(
                """
                os = { time = function() return $fakeTime end, clock = function() return 0 end }
                captured = nil
                local real = math.randomseed
                math.randomseed = function(s) captured = s; real(s) end
                """.trimIndent(),
                "stub.lua",
            ).call()
        globals.load(runtime, "ktox_random.lua").call()
        val captured = globals.get("captured")
        return if (captured.isnil()) null else captured.todouble()
    }

    @Test
    fun `loading the runtime seeds the global rng`() {
        assertNotNull(seedCapturedAt(1_000_000L), "ktox_random.lua never called math.randomseed")
    }

    @Test
    fun `the seed consumes the host clock`() {
        val early = seedCapturedAt(1_000_000L)
        val late = seedCapturedAt(2_000_000L)
        assertNotEquals(early, late, "two boots with different clocks derived the same seed")
    }

    @Test
    fun `a seeded vm still answers in-range rolls`() {
        val globals = JsePlatform.standardGlobals()
        globals.load(runtime, "ktox_random.lua").call()
        globals
            .load(
                """
                function probe()
                    for i = 1, 200 do
                        local v = ktox_random.nextInt(1, 101)
                        if v < 1 or v > 100 then return "out of range: " .. v end
                    end
                    return "ok"
                end
                """.trimIndent(),
                "probe.lua",
            ).call()
        assertTrue(globals.get("probe").call().tojstring() == "ok")
    }
}
