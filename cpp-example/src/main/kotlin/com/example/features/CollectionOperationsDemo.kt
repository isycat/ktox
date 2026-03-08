package com.example.features

/**
 * Demonstrates Kotlin collection operation transpilation to C++:
 *   `forEach { }`    → `ktox::forEach(c, [&](auto& it) { ... })`
 *   `map { }`        → `ktox::map(c, [&](auto& it) { return ...; })`
 *   `filter { }`     → `ktox::filter(c, [&](auto& it) { return ...; })`
 *   `any { }`        → `ktox::any(c, [&](auto& it) { return ...; })`
 *   `all { }`        → `ktox::all(c, [&](auto& it) { return ...; })`
 *   `.first()`       → `.front()`
 *   `.last()`        → `.back()`
 *   `.isEmpty()`     → `.empty()`
 *   `.isNotEmpty()`  → `!c.empty()`
 *   `.sorted()`      → `ktox::sorted(c)`
 *   `.reversed()`    → `ktox::reversed(c)`
 *   `.joinToString(sep)` → `ktox::joinToString(c, sep)`
 *   `.size`          → `.size()`
 */

fun demoForEach(): Int {
    val numbers = listOf(1, 2, 3, 4, 5)
    var total = 0
    numbers.forEach { total += it }
    return total
}

fun demoMap(): Int {
    val numbers = listOf(1, 2, 3, 4, 5)
    val doubled = numbers.map { it * 2 }
    return doubled.size
}

fun demoFilter(): Int {
    val numbers = listOf(-2, -1, 0, 1, 2, 3)
    val positives = numbers.filter { it > 0 }
    return positives.size
}

fun demoAnyAll(): Boolean {
    val numbers = listOf(1, 2, 3, 4, 5)
    val hasEven = numbers.any { it % 2 == 0 }
    val allPositive = numbers.all { it > 0 }
    return hasEven && allPositive
}

fun demoFirstLast(): Int {
    val numbers = listOf(10, 20, 30, 40, 50)
    val first = numbers.first()
    val last = numbers.last()
    return first + last
}

fun demoIsEmpty(): Boolean {
    val empty = listOf<Int>()
    val nonEmpty = listOf(1, 2, 3)
    return empty.isEmpty() && nonEmpty.isNotEmpty()
}

fun demoSortedReversed(): Int {
    val numbers = listOf(3, 1, 4, 1, 5, 9, 2, 6)
    val sorted = numbers.sorted()
    val reversed = numbers.reversed()
    return sorted.first() + reversed.first()
}

fun demoJoinToString(): String {
    val words = listOf("alpha", "beta", "gamma")
    return words.joinToString(", ")
}

fun demoCollectionSize(): Int {
    val items = listOf("a", "b", "c", "d")
    return items.size
}
