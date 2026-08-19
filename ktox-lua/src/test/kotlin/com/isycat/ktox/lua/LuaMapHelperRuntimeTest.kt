package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The RUNTIME contract of the MAP helpers in ktox-lib.lua, EXECUTED under LuaJ, with every expected
 * value produced by calling the REAL Kotlin stdlib in the test JVM — Kotlin parity by construction
 * rather than by the author's recollection.
 *
 * These are the quiet defects. `map.size` emitted `#(m)`, which is 0 for a string-keyed table — a
 * plain wrong NUMBER with no error anywhere, and invisible in review because `m.keys.size` (the
 * other spelling of the same question) was correct. `mapValues { it.value }` invoked its callback
 * with `(k, v)` while the emitter rendered a ONE-parameter lambda, so `it` bound to the KEY and
 * `it.value` was nil: a map of all-nil values, which in Lua IS an empty map. `map - listOf(keys)`
 * compared a key against a TABLE, so nothing ever matched and the "filtered" map came back whole.
 * None of them raise; the program just answers empty.
 */
class LuaMapHelperRuntimeTest {
    private fun eval(expr: String): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        return globals.load("return tostring($expr)", "map-helper-check.lua").call().tojstring()
    }

    /** How Kotlin's answer reads once lua has `tostring`ed it. */
    private fun expected(v: Any?): String =
        when (v) {
            null -> "nil"
            is Double -> if (v == Math.floor(v) && !v.isInfinite()) v.toInt().toString() else v.toString()
            else -> v.toString()
        }

    private fun check(cases: List<Triple<String, String, Any?>>) {
        for ((label, expr, kotlinAnswer) in cases) {
            assertEquals(expected(kotlinAnswer), eval(expr), "$label: `$expr` must answer what Kotlin answers")
        }
    }

    private val m = mapOf("a" to 1, "b" to 2, "c" to 0)
    private val luaM = """{["a"] = 1, ["b"] = 2, ["c"] = 0}"""

    @Test
    fun `mapSize counts entries, not the array part`() {
        check(
            listOf(
                // `#(m)` answered 0 here. The number, not an error.
                Triple("string keys", "ktox_mapSize($luaM)", m.size),
                Triple("empty", "ktox_mapSize({})", emptyMap<String, Int>().size),
                // Right only by ACCIDENT when the keys happen to be 1..n, which is what hid it.
                Triple("int keys", """ktox_mapSize({[1] = "x", [2] = "y"})""", mapOf(1 to "x", 2 to "y").size),
                Triple("sparse int keys", """ktox_mapSize({[3] = "x", [9] = "y"})""", mapOf(3 to "x", 9 to "y").size),
            ),
        )
    }

    @Test
    fun `mapValues and mapKeys hand the callback ONE entry, as Kotlin does`() {
        check(
            listOf(
                // Kotlin's lambda takes a Map.Entry, so `it.value` is THE canonical idiom. The
                // two-argument helper contract made `it` the KEY: nil arithmetic, or worse, nil values.
                Triple(
                    "entry .value",
                    """ktox_mapValues($luaM, function(e) return e.value * 2 end)["a"]""",
                    m.mapValues { it.value * 2 }["a"],
                ),
                Triple(
                    "entry .key",
                    """ktox_mapKeys($luaM, function(e) return e.key .. "!" end)["a!"]""",
                    m.mapKeys { it.key + "!" }["a!"],
                ),
                // The record carries [1]/[2] too, so BOTH destructuring stamps resolve against it.
                Triple(
                    "positional [2]",
                    """ktox_mapValues($luaM, function(e) return e[2] * 3 end)["b"]""",
                    m.mapValues { it.value * 3 }["b"],
                ),
                Triple(
                    "positional [1]",
                    """ktox_mapKeys($luaM, function(e) return e[1] .. "?" end)["c?"]""",
                    m.mapKeys { it.key + "?" }["c?"],
                ),
                // A zero VALUE must survive — it is not "absent".
                Triple(
                    "zero value",
                    """ktox_mapValues($luaM, function(e) return e.value end)["c"]""",
                    m.mapValues { it.value }["c"],
                ),
            ),
        )
    }

    @Test
    fun `any and none answer emptiness when no predicate is given`() {
        check(
            listOf(
                // `for i = 1, #t` never ran on a string-keyed table, so a NON-empty map answered false.
                Triple("map any()", "ktox_any($luaM)", m.any()),
                Triple("empty map any()", "ktox_any({})", emptyMap<String, Int>().any()),
                Triple("map none()", "ktox_none($luaM)", m.none()),
                Triple("empty map none()", "ktox_none({})", emptyMap<String, Int>().none()),
                // The same missing branch called a NIL `fn` on a non-empty list.
                Triple("list any()", "ktox_any({1, 2})", listOf(1, 2).any()),
                Triple("empty list any()", "ktox_any({})", emptyList<Int>().any()),
                Triple("list none()", "ktox_none({1, 2})", listOf(1, 2).none()),
            ),
        )
    }

    @Test
    fun `mapMinus removes every key in a collection operand`() {
        val dropped = m - listOf("a", "b")
        check(
            listOf(
                // `k ~= elem` against a TABLE is never equal, so the whole map came back.
                Triple("dropped a", """ktox_mapMinus($luaM, {"a", "b"})["a"]""", dropped["a"]),
                Triple("dropped b", """ktox_mapMinus($luaM, {"a", "b"})["b"]""", dropped["b"]),
                Triple("survivor", """ktox_mapMinus($luaM, {"a", "b"})["c"]""", dropped["c"]),
                Triple("size", """ktox_mapSize(ktox_mapMinus($luaM, {"a", "b"}))""", dropped.size),
                Triple("empty operand", """ktox_mapSize(ktox_mapMinus($luaM, {}))""", (m - emptyList()).size),
                Triple(
                    "absent key",
                    """ktox_mapSize(ktox_mapMinus($luaM, {"zz"}))""",
                    (m - listOf("zz")).size,
                ),
            ),
        )
    }

    @Test
    fun `mapPlusPairs inserts every pair in a collection operand`() {
        val merged = m + listOf("y" to 8, "z" to 9)
        check(
            listOf(
                // `#m2 > 0` read a LIST of pairs as a single Pair, keyed by the table `{"y", 8}`.
                Triple("second pair", """ktox_mapPlusPairs($luaM, {{"y", 8}, {"z", 9}})["z"]""", merged["z"]),
                Triple("first pair", """ktox_mapPlusPairs($luaM, {{"y", 8}, {"z", 9}})["y"]""", merged["y"]),
                Triple("original kept", """ktox_mapPlusPairs($luaM, {{"y", 8}, {"z", 9}})["a"]""", merged["a"]),
                Triple("size", """ktox_mapSize(ktox_mapPlusPairs($luaM, {{"y", 8}, {"z", 9}}))""", merged.size),
                // A later pair for an existing key WINS, as Kotlin's plus does.
                Triple(
                    "overwrite",
                    """ktox_mapPlusPairs($luaM, {{"a", 99}})["a"]""",
                    (m + listOf("a" to 99))["a"],
                ),
                Triple("empty operand", """ktox_mapSize(ktox_mapPlusPairs($luaM, {}))""", (m + emptyList()).size),
            ),
        )
    }

    @Test
    fun `pairsToMap keys a LIST of pairs by their first component`() {
        val ps = listOf("a" to 1, "b" to 2)
        val asMap = ps.toMap()
        check(
            listOf(
                // The shallow-copy `toMap` copied NUMERIC indices: {[1]={"a",1}, [2]={"b",2}}.
                Triple("first", """ktox_pairsToMap({{"a", 1}, {"b", 2}})["a"]""", asMap["a"]),
                Triple("second", """ktox_pairsToMap({{"a", 1}, {"b", 2}})["b"]""", asMap["b"]),
                Triple("size", """ktox_mapSize(ktox_pairsToMap({{"a", 1}, {"b", 2}}))""", asMap.size),
                Triple("empty", """ktox_mapSize(ktox_pairsToMap({}))""", emptyList<Pair<String, Int>>().toMap().size),
                // A later duplicate key WINS, as Kotlin's toMap does.
                Triple(
                    "duplicate key",
                    """ktox_pairsToMap({{"a", 1}, {"a", 2}})["a"]""",
                    listOf("a" to 1, "a" to 2).toMap()["a"],
                ),
            ),
        )
    }

    @Test
    fun `toMap produces an INDEPENDENT copy`() {
        // Kotlin's toMap/toMutableMap contract: writing to the copy must leave the source alone.
        val src = mutableMapOf("a" to 1)
        val copy = src.toMutableMap()
        copy["a"] = 9
        check(
            listOf(
                Triple(
                    "source untouched",
                    """(function() local s = {["a"] = 1} local c = ktox_toMap(s) c["a"] = 9 return s["a"] end)()""",
                    src["a"],
                ),
                Triple(
                    "copy written",
                    """(function() local s = {["a"] = 1} local c = ktox_toMap(s) c["a"] = 9 return c["a"] end)()""",
                    copy["a"],
                ),
            ),
        )
    }

    @Test
    fun `the ordered map keeps LinkedHashMap's insertion contract`() {
        check(
            listOf(
                // Duplicate keys: FIRST key's position, LAST value.
                Triple(
                    "duplicate key position",
                    """table.concat(ktox_keys(ktox_mapOf({{"b", 1}, {"a", 2}, {"b", 9}})), ",")""",
                    mapOf("b" to 1, "a" to 2, "b" to 9).keys.joinToString(","),
                ),
                Triple(
                    "duplicate key value",
                    """ktox_mapOf({{"b", 1}, {"a", 2}, {"b", 9}})["b"]""",
                    mapOf("b" to 1, "a" to 2, "b" to 9)["b"],
                ),
                // removeKey compacts the key list, so a re-added key APPENDS.
                Triple(
                    "remove then re-put appends",
                    """(function()
                        local m = ktox_mapOf({{"b", 1}, {"a", 2}, {"c", 3}})
                        ktox_removeKey(m, "b")
                        m["b"] = 9
                        return table.concat(ktox_keys(m), ",")
                    end)()""",
                    "a,c,b",
                ),
            ),
        )
    }

    @Test
    fun `mpairs degrades to pairs for a plain map and skips a raw-nil'd key`() {
        check(
            listOf(
                // A metatable-less map — the wire round-trip shape — must still iterate EVERY
                // entry (in pairs order, by contract).
                Triple(
                    "plain map iterates fully",
                    """(function()
                        local n = 0
                        for k, v in ktox_mpairs({["a"] = 1, ["b"] = 2, ["c"] = 3}) do n = n + v end
                        return n
                    end)()""",
                    6,
                ),
                // A raw-nil'd key stays on the key LIST but has no value — the walk must skip it,
                // not stop at it and not yield a nil value.
                Triple(
                    "raw-nil'd key is skipped",
                    """(function()
                        local m = ktox_mapOf({{"b", 1}, {"a", 2}, {"c", 3}})
                        m["a"] = nil
                        local parts = {}
                        for k in ktox_mpairs(m) do parts[#parts + 1] = k end
                        return table.concat(parts, ",")
                    end)()""",
                    "b,c",
                ),
                // ...and a re-put of that key keeps its ORIGINAL position (matching Kotlin's
                // put-on-existing-key, given the nil-value-means-absent divergence).
                Triple(
                    "raw-nil'd then re-put keeps position",
                    """(function()
                        local m = ktox_mapOf({{"b", 1}, {"a", 2}, {"c", 3}})
                        m["a"] = nil
                        m["a"] = 9
                        return table.concat(ktox_keys(m), ",")
                    end)()""",
                    "b,a,c",
                ),
            ),
        )
    }

    @Test
    fun `the sidecar never leaks into the table and stripping the metatable leaves a plain map`() {
        check(
            listOf(
                // next()-walking the raw table must see ONLY real entries — the shape Valve's
                // CustomGameEventManager serializes. Any __ktox_* field in the table itself
                // would go over the wire.
                Triple(
                    "raw walk sees only entries",
                    """(function()
                        local m = ktox_mapOf({{"b", 1}, {"a", 2}})
                        m["c"] = 3
                        local n, bad = 0, false
                        local k, v = next(m)
                        while k ~= nil do
                            n = n + 1
                            if type(k) == "string" and k:find("__ktox") then bad = true end
                            k, v = next(m, k)
                        end
                        return tostring(n) .. "," .. tostring(bad)
                    end)()""",
                    "3,false",
                ),
                // The degradation contract: a stripped map is a well-formed plain map.
                Triple(
                    "stripped map still reads and iterates",
                    """(function()
                        local m = ktox_mapOf({{"b", 1}, {"a", 2}})
                        setmetatable(m, nil)
                        local n = 0
                        for k, v in ktox_mpairs(m) do n = n + v end
                        return tostring(m["b"]) .. "," .. tostring(n)
                    end)()""",
                    "1,3",
                ),
                // A plain non-empty map never GROWS a sidecar: helpers must not bolt a partial
                // key list onto it (worse than none), so its derived copies are ordered but the
                // original stays pairs-contract plain.
                Triple(
                    "plain map stays plain through reads",
                    """(function()
                        local m = {["a"] = 1, ["b"] = 2}
                        ktox_keys(m)
                        ktox_mapSize(m)
                        return tostring(getmetatable(m) == nil)
                    end)()""",
                    "true",
                ),
            ),
        )
    }
}
