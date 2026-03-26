package com.example.features

/**
 * Demonstrates:
 *   - Infix functions → C++ regular member/free calls (e.g. `a dot b` → `a.dot(b)`)
 *   - `val`/`var` properties with explicit getters → `getX()` const member functions
 *   - `when` with block body branches → C++ if/else chains with inline blocks
 *   - Implicit returns (last expression in a block) → `return <expr>;`
 */

// -----------------------------------------------------------------------
// Infix functions
// -----------------------------------------------------------------------

class Vector2(
    val x: Int,
    val y: Int,
) {
    /** Dot-product demonstrated as an infix function. */
    infix fun dot(other: Vector2): Int = x * other.x + y * other.y

    /** Manhattan distance as an infix function. */
    infix fun manhattanDistanceTo(other: Vector2): Int {
        val dx = if (x > other.x) x - other.x else other.x - x
        val dy = if (y > other.y) y - other.y else other.y - y
        return dx + dy
    }
}

/** Top-level infix extension function. */
infix fun String.surroundWith(delimiter: String): String = delimiter + this + delimiter

fun demoInfix(): String {
    var a = Vector2(3, 4)
    var b = Vector2(1, 2)
    val dotProduct = a dot b
    val dist = a manhattanDistanceTo b
    val surrounded = "hello" surroundWith "**"
    return "$dotProduct:$dist:$surrounded"
}

// -----------------------------------------------------------------------
// Properties with explicit getters
// -----------------------------------------------------------------------

class Rectangle(
    val width: Int,
    val height: Int,
) {
    /** Computed getter — no backing field. */
    val area: Int get() = width * height

    /** Computed getter with block body. */
    val perimeter: Int
        get() {
            return 2 * (width + height)
        }

    /** var property with getter and setter using the backing field. */
    var label: String = ""
        get() = field.uppercase()
        set(value) {
            field = value.trim()
        }
}

fun demoPropertyGetters(): String {
    val r = Rectangle(4, 5)
    return "${r.area}:${r.perimeter}"
}

fun demoPropertySetter(): String {
    var r = Rectangle(1, 1)
    r.label = "  hello  "
    return r.label
}

// -----------------------------------------------------------------------
// when with block body branches
// -----------------------------------------------------------------------

fun demoWhenBlock(n: Int): String =
    when (n) {
        1 -> {
            val msg = "one"
            msg
        }

        2 -> {
            val msg = "two"
            msg
        }

        else -> {
            val msg = "other"
            msg
        }
    }

fun demoWhenBlockStatement(n: Int): String {
    var result = "none"
    when (n) {
        0 -> {
            val base = "zero"
            result = base
        }

        else -> {
            val base = "nonzero"
            result = "$base($n)"
        }
    }
    return result
}

// -----------------------------------------------------------------------
// Implicit returns (last expression in a block is the return value)
// -----------------------------------------------------------------------

/** Block body whose value is the last expression (used via run { }). */
fun demoImplicitReturn(): Int {
    val result =
        run {
            val a = 10
            val b = 20
            a + b
        }
    return result
}

/** Implicit return inside a let lambda with multiple statements. */
fun demoImplicitReturnLambda(): String {
    val value =
        "  kotlin  ".let {
            val trimmed = it.trim()
            trimmed.uppercase()
        }
    return value
}
