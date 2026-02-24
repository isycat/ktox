package com.example.features

/**
 * Demonstrates:
 *   - Enum classes: emitted as local tables with string values
 *   - Object declarations (singletons): emitted as local tables with static functions
 *   - `when` expression: emitted as an immediately-invoked function
 *
 * `demoEnum()`, `demoObject()`, and `demoWhen()` are global functions accessible
 * from Main.lua after `require("features/Shapes")`.
 */
enum class Color { RED, GREEN, BLUE }

object ShapeRegistry {
    fun getDefaultColor(): String = "RED"
}

class Shapes

fun demoEnum(): Color = Color.RED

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
