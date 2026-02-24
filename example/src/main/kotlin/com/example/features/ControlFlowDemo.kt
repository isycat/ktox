package com.example.features

/**
 * Demonstrates control-flow constructs:
 *   - `for` over a numeric range (`..`)
 *   - `while` loop
 *   - `if` expression used as a value (inline ternary)
 *   - String template concatenation
 *
 * `demoControlFlow()` and `demoStringTemplate()` are global functions accessible
 * from Main.lua after `require("features/ControlFlowDemo")`.
 */
class ControlFlowDemo

fun demoControlFlow(): Int {
    var sum = 0
    for (i in 1..5) {
        sum = sum + i
    }
    var x = 10
    while (x > 5) {
        x = x - 1
    }
    // if expression: (sum == 15 and sum + x or 0) → 15 + 5 = 20
    val result = if (sum == 15) { sum + x } else { 0 }
    return result
}

fun demoStringTemplate(): String {
    val lang = "Lua"
    val version = 5
    return "Running on ${lang} ${version}"
}
