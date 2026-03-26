package com.example.features

/**
 * Demonstrates control-flow constructs:
 *   - `for` over a numeric range (`..`)
 *   - `while` loop
 *   - `if` expression used as a value (ternary in C++)
 */

fun demoControlFlow(): Int {
    var sum = 0
    for (i in 1..5) {
        sum += i
    }
    var x = 10
    while (x > 5) {
        x = x - 1
    }
    val result =
        if (sum == 15) {
            sum + x
        } else {
            0
        }
    return result
}

fun demoRanges(): Int {
    var total = 0
    for (i in 0 until 5) {
        total += i
    }
    for (i in 5 downTo 1) {
        total += i
    }
    return total
}

fun demoStringTemplate(): String {
    val lang = "C++"
    val version = 17
    return "Running on $lang ${version + 3}"
}

fun demoDoWhile(): Int {
    var n = 0
    do {
        n++
    } while (n < 5)
    return n
}
