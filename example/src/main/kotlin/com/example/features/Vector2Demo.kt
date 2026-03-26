package com.example.features

import com.isycat.ktox.lua.CallConstructorClass

/**
 * A 2D floating-point point annotated with [@CallConstructorClass].
 *
 * This demonstrates that the annotation-driven transpiler override works across
 * project boundaries: [CallConstructorClass] is defined in the `ktox-lua` module
 * (a compile-time dependency), yet the transpiler correctly detects it and emits
 * `FPoint(x, y)` at call sites instead of the default Lua `FPoint:new(x, y)`.
 *
 * This is the typical use-case for Lua libraries that register themselves via a
 * `__call` metamethod rather than exposing a `:new()` constructor.
 */
@CallConstructorClass
class FPoint(
    val x: Double,
    val y: Double,
) {
    operator fun plus(other: FPoint): FPoint = FPoint(this.x + other.x, this.y + other.y)

    override fun toString(): String = "FPoint(${this.x}, ${this.y})"
}

/**
 * Demonstrates that [@CallConstructorClass] emits `FPoint(x, y)` rather than
 * `FPoint:new(x, y)` at every call site.
 */
fun demoCallConstructorClass(): String {
    val a = FPoint(1.0, 2.0)
    val b = FPoint(3.0, 4.0)
    val c = a + b
    return c.toString()
}
