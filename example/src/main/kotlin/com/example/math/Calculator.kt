package com.example.math

/**
 * Simple calculator class demonstrating multi-file transpilation.
 * This file is transpiled to `com/example/math/Calculator.lua` and
 * required from `Main.lua` via `local Calculator = require("com/example/math/Calculator")`.
 */
class Calculator {
    fun add(a: Int, b: Int): Int = a + b
    fun multiply(a: Int, b: Int): Int = a * b
}
