package com.example

import com.example.math.Calculator

/**
 * Entry point for the example script.
 *
 * When transpiled, the generated `Main.lua` file will contain:
 *   local Calculator = require("com/example/math/Calculator")
 * demonstrating multi-file support via Lua's require mechanism.
 *
 * Run transpilation with:
 *   ./gradlew transpileKotlinToLua
 * Output is written to build/generated/lua/.
 */
fun main() {
    val calc = Calculator()
    val sum = calc.add(2, 3)
    val product = calc.multiply(4, 5)
    println(sum)
    println(product)
}
