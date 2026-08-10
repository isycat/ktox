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
}
