package com.example.features

/**
 * Demonstrates:
 *   - Enum classes → C++ `enum class`
 *   - Object declarations (singletons) → C++ struct with static `instance()`
 *   - `when` statement and expression → C++ `if`/`else if`/`else` chains
 *   - `when` expression with block branches (last expression is implicit return)
 */
enum class Color { RED, GREEN, BLUE }

object ShapeRegistry {
    fun getDefaultColor(): String = "RED"
    fun colorName(c: Color): String = when (c) {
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

fun demoWhenExpression(n: Int): String = when {
    n < 0 -> "negative"
    n == 0 -> "zero"
    n < 10 -> "small"
    else -> "large"
}

/**
 * Demonstrates a `when` expression where branches contain block bodies.
 *
 * The last expression in each block is the implicit return value for that branch.
 * In C++ this is emitted as an IIFE (`[&]() { ... }()`) with `return` on the
 * last statement.  All branches return `std::string` (via string templates) so the
 * lambda return type is consistently deduced.
 */
fun demoWhenBlock(n: Int): String = when {
    n < 0 -> {
        val abs = -n
        "negative: $abs"
    }
    n == 0 -> {
        val tag = "zero"
        "is $tag"
    }
    else -> {
        val msg = "positive"
        "$msg: $n"
    }
}

