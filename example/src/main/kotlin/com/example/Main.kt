package com.example

import com.example.math.Calculator

/**
 * Entry point for the example script.
 *
 * When transpiled with `rootNamespace = "com.example"`, the generated
 * `Main.lua` file will contain:
 *   local Calculator = require("math/Calculator")
 * demonstrating multi-file support and root-namespace path stripping.
 *
 * Run transpilation with:
 *   ./gradlew transpileKotlinToLua   (from the example/ directory)
 * Output is written to build/generated/lua/.
 */
fun main() {
    val calc = Calculator()
    val sum = calc.add(2, 3)
    val product = calc.multiply(4, 5)
    println(sum)
    println(product)
}
