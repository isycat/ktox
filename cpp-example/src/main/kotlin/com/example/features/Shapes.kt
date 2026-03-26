package com.example.features

/**
 * Demonstrates:
 *   - Enum classes → C++ `enum class`
 *   - Object declarations (singletons) → C++ struct with static `instance()`
 *   - `when` statement and expression → C++ `if`/`else if`/`else` chains
 */
enum class Color { RED, GREEN, BLUE }

object ShapeRegistry {
    fun getDefaultColor(): String = "RED"

    fun colorName(c: Color): String =
        when (c) {
            Color.RED -> "red"
            Color.GREEN -> "green"
            Color.BLUE -> "blue"
            else -> "unknown"
        }
}

fun demoEnum(): String = ShapeRegistry.colorName(Color.RED)

fun demoObject(): String = ShapeRegistry.getDefaultColor()

fun demoWhen(n: Int): String {
    var result = "other"
    when (n) {
        1 -> result = "one"
        2 -> result = "two"
        3 -> result = "three"
    }
    return result
}

fun demoWhenExpression(n: Int): String =
    when {
        n < 0 -> "negative"
        n == 0 -> "zero"
        n < 10 -> "small"
        else -> "large"
    }
