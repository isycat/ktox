package com.example.features

/**
 * Demonstrates Kotlin map operations transpiled to C++:
 *   `mapOf(k to v)`             → `std::unordered_map<K,V>{std::make_pair(k, v), ...}`
 *   `mutableMapOf()`            → `std::unordered_map<K,V>{}`
 *   `map[key] = value`          → `map[key] = value`
 *   `map[key]`                  → `map[key]`
 *   `map.containsKey(k)`        → `map.count(k) > 0`
 *   `map.containsValue(v)`      → `ktox::containsValue(map, v)`
 *   `map.getOrDefault(k, d)`    → `ktox::getOrDefault(map, k, d)`
 *   `map.isEmpty()`             → `map.empty()`
 *   `map.isNotEmpty()`          → `!map.empty()`
 *   `map.size`                  → `map.size()`
 *   `map.keys`                  → `ktox::keys(map)`
 *   `map.values`                → `ktox::values(map)`
 *   `map.mapValues { }`         → `ktox::mapValues(map, lambda)`
 *   `map.mapKeys { }`           → `ktox::mapKeys(map, lambda)`
 *   `map.filterKeys { }`        → `ktox::filterKeys(map, lambda)`
 *   `map.filterValues { }`      → `ktox::filterValues(map, lambda)`
 *   `for ((k, v) in map)`       → `for (auto& [k, v] : map)`
 *   `list.toMap()`              → `ktox::toMap(list)`
 */

fun demoBuildMap(): Int {
    var scores = mutableMapOf<String, Int>()
    scores["alice"] = 95
    scores["bob"] = 87
    scores["carol"] = 92
    return scores.size
}

fun demoMapLiteral(): Int {
    val colors = mapOf("red" to 1, "green" to 2, "blue" to 3)
    return colors.size
}

fun demoMapAccess(): Int {
    var m = mutableMapOf<String, Int>()
    m["x"] = 10
    m["y"] = 20
    return m.getOrDefault("x", 0) + m.getOrDefault("y", 0)
}

fun demoContainsKey(): Boolean {
    val m = mapOf("a" to 1, "b" to 2)
    return m.containsKey("a") && !m.containsKey("z")
}

fun demoGetOrDefault(): Int {
    val m = mapOf("x" to 42)
    val found = m.getOrDefault("x", 0)
    val missing = m.getOrDefault("z", 99)
    return found + missing
}

fun demoMapIsEmpty(): Boolean {
    val empty = mutableMapOf<String, Int>()
    val nonempty = mapOf("a" to 1)
    return empty.isEmpty() && nonempty.isNotEmpty()
}

fun demoMapSize(): Int {
    val m = mapOf("a" to 1, "b" to 2, "c" to 3)
    return m.size
}

fun demoMapKeys(): Int {
    val m = mapOf("a" to 1, "b" to 2, "c" to 3)
    val ks = m.keys
    return ks.size
}

fun demoMapValues(): Int {
    val m = mapOf("a" to 1, "b" to 2, "c" to 3)
    val vs = m.values
    return vs.size
}

fun demoMapValuesTransform(): Int {
    val m = mapOf("a" to 1, "b" to 2, "c" to 3)
    val filtered = m.filterValues { it > 1 }
    return filtered.size
}

fun demoFilterKeys(): Int {
    val m = mapOf("apple" to 1, "banana" to 2, "avocado" to 3)
    val aKeys = m.filterKeys { it.startsWith("a") }
    return aKeys.size
}

fun demoFilterValues(): Int {
    val m = mapOf("a" to 1, "b" to 2, "c" to 3, "d" to 4)
    val large = m.filterValues { it > 2 }
    return large.size
}

fun demoForEachMap(): Int {
    val m = mapOf("x" to 1, "y" to 2, "z" to 3)
    var total = 0
    for ((k, v) in m) {
        total += v
    }
    return total
}

fun demoPairsToMap(): Int {
    val pairs = listOf<Pair<String, Int>>(Pair("a", 1), Pair("b", 2), Pair("c", 3))
    val m = pairs.toMap()
    return m.size
}
