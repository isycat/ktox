package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin's `sorted*`/`sortedWith` are STABLE — equal elements keep their source order — but
 * lua's `table.sort` is NOT. The lib sorts route through `ktox_stable_sorted` (index
 * tie-break); these tests EXECUTE the lib under LuaJ and prove equal-key runs stay in
 * source order (#145: multi-key two-pass sorts and tie determinism both depend on it).
 */
class LuaStableSortTest {
    private fun run(script: String): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        // Preload the sequence module (its loaded-flag guard makes ktox_asSequence skip the
        // require, which has no lua path under LuaJ).
        val seq = checkNotNull(javaClass.getResource("/ktox_sequence.lua")) { "ktox_sequence.lua not on classpath" }
        globals.load(seq.readText(), "ktox_sequence.lua").call()
        return globals.load(script, "stable-sort-check.lua").call().tojstring()
    }

    @Test
    fun `sortedBy keeps equal-key elements in source order`() {
        val out = run(
            """
            local t = {
                {k = 2, tag = "a"}, {k = 1, tag = "b"}, {k = 2, tag = "c"},
                {k = 1, tag = "d"}, {k = 2, tag = "e"},
            }
            local r = ktox_sortedBy(t, function(e) return e.k end)
            local tags = {}
            for i = 1, #r do tags[i] = r[i].tag end
            return table.concat(tags)
            """.trimIndent(),
        )
        assertEquals("bdace", out)
    }

    @Test
    fun `sortedByDescending keeps equal-key elements in source order`() {
        val out = run(
            """
            local t = {
                {k = 1, tag = "a"}, {k = 2, tag = "b"}, {k = 1, tag = "c"},
                {k = 2, tag = "d"}, {k = 1, tag = "e"},
            }
            local r = ktox_sortedByDescending(t, function(e) return e.k end)
            local tags = {}
            for i = 1, #r do tags[i] = r[i].tag end
            return table.concat(tags)
            """.trimIndent(),
        )
        assertEquals("bdace", out)
    }

    @Test
    fun `sortedWith keeps comparator-equal elements in source order`() {
        val out = run(
            """
            local t = {
                {k = 3, tag = "a"}, {k = 3, tag = "b"}, {k = 1, tag = "c"},
                {k = 3, tag = "d"}, {k = 1, tag = "e"},
            }
            local r = ktox_sortedWith(t, function(a, b) return a.k - b.k end)
            local tags = {}
            for i = 1, #r do tags[i] = r[i].tag end
            return table.concat(tags)
            """.trimIndent(),
        )
        assertEquals("ceabd", out)
    }

    @Test
    fun `two-pass multi-key sort orders by primary then secondary`() {
        // The stable multi-key idiom: sort by the SECONDARY key first, then stable-sort by
        // the PRIMARY — pocket2's move selector (priority desc, damage desc on ties).
        val out = run(
            """
            local t = {
                {p = 1, d = 5, tag = "a"}, {p = 2, d = 1, tag = "b"}, {p = 2, d = 9, tag = "c"},
                {p = 1, d = 7, tag = "d"}, {p = 2, d = 9, tag = "e"},
            }
            local r = ktox_sortedByDescending(t, function(x) return x.d end)
            r = ktox_sortedByDescending(r, function(x) return x.p end)
            local tags = {}
            for i = 1, #r do tags[i] = r[i].tag end
            return table.concat(tags)
            """.trimIndent(),
        )
        // p=2 first (d: 9,9,1 with c before e — source order among equal d), then p=1 (d: 7,5).
        assertEquals("cebda", out)
    }

    @Test
    fun `sequence sortedByDescending is stable and chainable`() {
        // The SEQUENCE path (KtoxSequence methods) sorts through the same stable core —
        // pocket2's move selector sorts inside an asSequence chain.
        val out = run(
            """
            local t = {
                {p = 1, d = 5, tag = "a"}, {p = 2, d = 1, tag = "b"}, {p = 2, d = 9, tag = "c"},
                {p = 1, d = 7, tag = "d"}, {p = 2, d = 9, tag = "e"},
            }
            local r = ktox_asSequence(t)
                :sortedByDescending(function(x) return x.d end)
                :sortedByDescending(function(x) return x.p end)
                :toList()
            local tags = {}
            for i = 1, #r do tags[i] = r[i].tag end
            return table.concat(tags)
            """.trimIndent(),
        )
        assertEquals("cebda", out)
    }

    @Test
    fun `sequence sortedWith takes a Kotlin three-way comparator`() {
        // table.sort(t, cmp) treated ANY nonzero comparator return as "less" — a Kotlin
        // 3-way comparator (negative/zero/positive) must convert to a boolean less-fn.
        val out = run(
            """
            local t = { {k = 2, tag = "a"}, {k = 1, tag = "b"}, {k = 3, tag = "c"} }
            local r = ktox_asSequence(t):sortedWith(function(a, b) return a.k - b.k end):toList()
            local tags = {}
            for i = 1, #r do tags[i] = r[i].tag end
            return table.concat(tags)
            """.trimIndent(),
        )
        assertEquals("bac", out)
    }
}
