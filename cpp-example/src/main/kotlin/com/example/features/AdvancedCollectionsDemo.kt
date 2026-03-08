package com.example.features

/**
 * Demonstrates advanced Kotlin collection operations transpiled to C++:
 *   `flatMap { }`          → `ktox::flatMap(c, lambda)`
 *   `zip(other)`           → `ktox::zip(c, other)`
 *   `take(n)`              → `ktox::take(c, n)`
 *   `drop(n)`              → `ktox::drop(c, n)`
 *   `takeWhile { }`        → `ktox::take_while(c, lambda)`
 *   `dropWhile { }`        → `ktox::drop_while(c, lambda)`
 *   `distinct()`           → `ktox::distinct(c)`
 *   `sum()`                → `ktox::sum(c)`
 *   `sumOf { }`            → `ktox::sumOf(c, lambda)`
 *   `fold(seed) { }`       → `ktox::fold(c, seed, lambda)`
 *   `reduce { }`           → `ktox::reduce(c, lambda)`
 *   `forEachIndexed { }`   → `ktox::forEachIndexed(c, lambda)`
 *   `mapIndexed { }`       → `ktox::mapIndexed(c, lambda)`
 *   `filterIndexed { }`    → `ktox::filterIndexed(c, lambda)`
 *   `groupBy { }`          → `ktox::groupBy(c, lambda)`
 *   `associateBy { }`      → `ktox::associateBy(c, lambda)`
 *   `sortedBy { }`         → `ktox::sortedBy(c, lambda)`
 *   `sortedByDescending { }` → `ktox::sortedByDescending(c, lambda)`
 *   `minByOrNull { }`      → `ktox::minByOrNull(c, lambda)`
 *   `maxByOrNull { }`      → `ktox::maxByOrNull(c, lambda)`
 *   `flatten()`            → `ktox::flatten(c)`
 *   `.plus(other)`         → `ktox::concat(c, other)`
 */

fun demoFlatMap(): Int {
    val nested = listOf(listOf(1, 2), listOf(3, 4), listOf(5))
    val flat = nested.flatMap { it }
    return flat.size
}

fun demoZip(): Int {
    val a = listOf(1, 2, 3)
    val b = listOf(10, 20, 30)
    val pairs = a.zip(b)
    return pairs.size
}

fun demoTakeDrop(): Int {
    val nums = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
    val taken = nums.take(3)
    val dropped = nums.drop(7)
    return taken.size + dropped.size
}

fun demoTakeDropWhile(): Int {
    val nums = listOf(1, 2, 3, 4, 5, 6, 7)
    val small = nums.takeWhile { it < 4 }
    val large = nums.dropWhile { it < 5 }
    return small.size + large.size
}

fun demoDistinct(): Int {
    val dupes = listOf(1, 2, 2, 3, 3, 3, 4)
    val unique = dupes.distinct()
    return unique.size
}

fun demoSum(): Int {
    val nums = listOf(1, 2, 3, 4, 5)
    return nums.sum()
}

fun demoSumOf(): Int {
    val words = listOf<String>("hello", "world", "kotlin")
    return words.sumOf { it.length }
}

fun demoFold(): Int {
    val nums = listOf(1, 2, 3, 4, 5)
    return nums.fold(0) { acc, it -> acc + it }
}

fun demoReduce(): Int {
    val nums = listOf(1, 2, 3, 4, 5)
    return nums.reduce { acc, it -> acc + it }
}

fun demoForEachIndexed(): Int {
    val items = listOf<String>("a", "b", "c")
    var total = 0
    items.forEachIndexed { index, _ -> total += index }
    return total
}

fun demoMapIndexed(): Int {
    val items = listOf<String>("x", "y", "z")
    val indexed = items.mapIndexed { index, _ -> index * 2 }
    return indexed.size
}

fun demoFilterIndexed(): Int {
    val nums = listOf(10, 20, 30, 40, 50)
    val evens = nums.filterIndexed { index, _ -> index % 2 == 0 }
    return evens.size
}

fun demoGroupBy(): Int {
    val nums = listOf(1, 2, 3, 4, 5, 6)
    val grouped = nums.groupBy { it % 2 }
    return grouped.size
}

fun demoAssociateBy(): Int {
    val words = listOf<String>("apple", "banana", "cherry")
    val byLength = words.associateBy { it.length }
    return byLength.size
}

fun demoSortedBy(): Int {
    val words = listOf<String>("banana", "apple", "cherry", "date")
    val sorted = words.sortedBy { it.length }
    return sorted.size
}

fun demoSortedByDescending(): Int {
    val words = listOf<String>("banana", "apple", "cherry", "date")
    val sorted = words.sortedByDescending { it.length }
    return sorted.size
}

fun demoMinMaxByOrNull(): Boolean {
    val nums = listOf(3, 1, 4, 1, 5, 9, 2, 6)
    val minVal = nums.minByOrNull { it }
    val maxVal = nums.maxByOrNull { it }
    return minVal != null && maxVal != null
}

fun demoFlatten(): Int {
    val nested = listOf(listOf(1, 2, 3), listOf(4, 5), listOf(6))
    val flat = nested.flatten()
    return flat.size
}

fun demoConcat(): Int {
    val a = listOf(1, 2, 3)
    val b = listOf(4, 5, 6)
    val combined = a.plus(b)
    return combined.size
}
