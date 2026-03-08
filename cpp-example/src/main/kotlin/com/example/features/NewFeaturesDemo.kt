package com.example.features

/**
 * Demonstrates newly supported C++ transpilation features:
 *   - Scope functions: let, also, apply, run, takeIf
 *   - Destructuring declarations → C++17 structured bindings
 *   - `typealias` → C++ `using` declaration
 *   - Function types → std::function
 *   - String interpolation via ktox::toString (works for any streamable type)
 */

// typealias examples
typealias Score = Int
typealias NamedScore = Pair<String, Int>
typealias Transformer = (Int) -> Int

// Higher-order function using function types
fun transform(x: Int, op: Transformer): Int = op(x)

fun applyTwice(x: Int, op: Transformer): Int {
    return op(op(x))
}

fun demoNewLet(): Int {
    val x = 5
    return x.let { it * 2 }
}

fun demoNewAlso(): String {
    var log = ""
    val result = 42.also { log = "value=$it" }
    return "$result:$log"
}

fun demoNewRun(): String {
    val greeting = run {
        val prefix = "Hello"
        val world = "World"
        "$prefix, $world!"
    }
    return greeting
}

fun demoNewTakeIf(): Int {
    val n = 7
    val result = n.takeIf { it > 5 } ?: -1
    return result
}

fun demoDestructuring(): String {
    val pair = Pair(10, "hello")
    val (num, str) = pair
    return "$str:$num"
}

fun demoTypealias(): Int {
    val score: Score = 100
    return transform(score) { it + 50 }
}

fun demoFunctionType(): Int {
    val doubled: Transformer = { it * 2 }
    return applyTwice(3, doubled)
}

fun demoStringInterpolation(): String {
    val name = "World"
    val count = 42
    return "Hello, $name! Count: $count"
}
