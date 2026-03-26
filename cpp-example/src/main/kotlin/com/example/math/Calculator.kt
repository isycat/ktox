package com.example.math

/**
 * Simple calculator class demonstrating multi-file transpilation.
 * This file is transpiled to `math/Calculator.hpp` (the `com.example`
 * root namespace is stripped) and included from `Main.hpp` via
 * `#include "math/Calculator.hpp"`.
 */
class Calculator {
    fun add(
        a: Int,
        b: Int,
    ): Int = a + b

    fun multiply(
        a: Int,
        b: Int,
    ): Int = a * b

    fun divide(
        a: Double,
        b: Double,
    ): Double = a / b

    fun isPositive(n: Int): Boolean = n > 0
}
