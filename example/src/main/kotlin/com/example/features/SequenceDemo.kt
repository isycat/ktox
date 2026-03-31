package com.example.features

/**
 * Demonstrates Kotlin sequence operations transpiled to KtoxSequence lazy chains.
 *
 * Presence of `.asSequence()` / `sequenceOf` / `generateSequence` in this file causes
 * the transpiler to deploy `ktox_sequence.lua` to the output directory, making it
 * available for `require("ktox_sequence")` in `test_sequence.lua`.
 *
 * Each function returns a checksum so the compiler cannot eliminate it as dead code.
 */
class SequenceDemo

/**
 * filter + map + take chain via a lazy sequence.
 * Returns sum of the first 3 even numbers doubled: 2*10 + 4*10 + 6*10 = 120.
 */
fun demoSequenceFilterMapTake(): Int {
    val numbers = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
    return numbers.asSequence()
        .filter { it % 2 == 0 }
        .map { it * 10 }
        .take(3)
        .fold(0) { acc, v -> acc + v }
    // 20 + 40 + 60 = 120
}

/**
 * any / all / none via sequence — short-circuit terminals.
 * Returns 3 (T + T + T).
 */
fun demoSequenceShortCircuit(): Int {
    val numbers = listOf(1, 2, 3, 4, 5)
    val hasEven = numbers.asSequence().any { it % 2 == 0 }    // true
    val allPositive = numbers.asSequence().all { it > 0 }      // true
    val noneNegative = numbers.asSequence().none { it < 0 }    // true
    return (if (hasEven) 1 else 0) + (if (allPositive) 1 else 0) + (if (noneNegative) 1 else 0)
    // 1 + 1 + 1 = 3
}

/**
 * distinct + sorted via sequence.
 * Returns sum of distinct sorted values: 1 + 2 + 3 = 6.
 */
fun demoSequenceDistinctSorted(): Int {
    val numbers = listOf(3, 1, 2, 1, 3, 2)
    return numbers.asSequence()
        .distinct()
        .sorted()
        .fold(0) { acc, v -> acc + v }
    // 1 + 2 + 3 = 6
}

/**
 * sequenceOf constructor with filter+map chain.
 * Returns sum of doubled even numbers: 2*2 + 4*2 = 12.
 */
fun demoSequenceOf(): Int {
    return sequenceOf(1, 2, 3, 4, 5)
        .filter { it % 2 == 0 }
        .map { it * 2 }
        .fold(0) { acc, v -> acc + v }
    // (2*2) + (4*2) = 4 + 8 = 12
}

/**
 * generateSequence: produces naturals 1..5, returns their sum = 15.
 */
fun demoGenerateSequence(): Int {
    return generateSequence(1) { if (it < 5) it + 1 else null }
        .fold(0) { acc, v -> acc + v }
    // 1+2+3+4+5 = 15
}

/**
 * plusElement on a sequence: append 6 to a 1..5 sequence, return sum = 21.
 */
fun demoSequencePlusElement(): Int {
    return listOf(1, 2, 3, 4, 5).asSequence()
        .plusElement(6)
        .fold(0) { acc, v -> acc + v }
    // 1+2+3+4+5+6 = 21
}

/**
 * minusElement on a sequence: remove first 3 from {1,2,3,4,5}, return sum = 12.
 */
fun demoSequenceMinusElement(): Int {
    return listOf(1, 2, 3, 4, 5).asSequence()
        .minusElement(3)
        .fold(0) { acc, v -> acc + v }
    // 1+2+4+5 = 12
}
