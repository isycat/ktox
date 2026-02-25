package com.example.features

/**
 * Demonstrates Kotlin map functions transpiled to ktox-lib.lua helpers.
 *
 * `demoMaps()` is a global function accessible from Main.lua after
 * `require("features/MapDemo")`.
 */
class MapDemo

fun demoMaps(): Int {
    val scores = mapOf("alice" to 10, "bob" to 20, "carol" to 15)
    val empty = emptyMap<String, Int>()
    val mutable = mutableMapOf("x" to 1)

    // containsKey / containsValue
    val hasAlice = scores.containsKey("alice")      // true
    val hasScore10 = scores.containsValue(10)       // true

    // getOrDefault / getOrElse
    val aliceScore = scores.getOrDefault("alice", 0)  // 10
    val daveScore = scores.getOrDefault("dave", 0)    // 0
    val elseScore = scores.getOrElse("eve") { -1 }    // -1

    // keys / values
    val names = scores.keys    // ["alice", "bob", "carol"]
    val vals = scores.values   // [10, 20, 15]

    // mapValues / mapKeys
    val doubled = scores.mapValues { k, v -> v * 2 }
    val upper = scores.mapKeys { k, v -> k + "_player" }

    // filterKeys / filterValues
    val filtered = scores.filterKeys { k -> k != "bob" }
    val highScores = scores.filterValues { v -> v >= 15 }

    // toMap
    val copy = scores.toMap()

    return aliceScore + daveScore + elseScore + (if (hasAlice) 1 else 0) + (if (hasScore10) 1 else 0)
    // 10 + 0 + (-1) + 1 + 1 = 11
}
