package com.example.features

/**
 * Demonstrates control-flow constructs:
 *   - `for` over a numeric range (`..`)
 *   - `while` loop
 *   - `if` expression used as a value (ternary in C++)
 *   - Implicit returns: last expression of a block/lambda is the result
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
    val result = if (sum == 15) sum + x else 0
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

/**
 * Demonstrates implicit returns from a block expression.
 *
 * The `run { }` block is translated to `ktox::run([&]() { ... })` in C++; the
 * last expression in the block is the implicit return value.
 * Similarly, the lambda passed to `let` implicitly returns its last expression.
 */
fun demoImplicitReturn(): Int {
    val blockResult = run {
        val a = 3
        val b = 4
        a + b
    }
    val letResult = blockResult.let { n ->
        val doubled = n * 2
        doubled + 1
    }
    return letResult
}

