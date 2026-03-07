package com.example.features

/**
 * Demonstrates class features:
 *   - Body properties with initializers
 *   - Member functions
 *   - Interfaces → pure-virtual C++ structs
 *   - Generic classes → C++ templates
 *   - Companion objects → static members
 *   - Data-like classes
 *   - Infix member functions
 *   - Properties with explicit getters
 */

/** Class with a mutable body property. */
class Counter {
    var count: Int = 0

    fun increment(): Int {
        this.count++
        return this.count
    }

    fun reset() {
        this.count = 0
    }

    fun readCount(): Int = this.count
}

/** Interface → C++ pure-virtual struct. */
interface Describable {
    fun describe(): String
}

/** Class implementing an interface. */
class Product(val name: String, val price: Int) : Describable {
    override fun describe(): String = "${this.name}: ${this.price}"
}

/** Generic container — transpiles to a C++ `template <typename T> struct Box`. */
class Box<T>(val value: T) {
    fun get(): T = this.value
}

/** Class with a companion object providing factory methods. */
class Config(val host: String, val port: Int) {
    companion object {
        val DEFAULT_PORT = 8080
        fun getDefault(): Config = Config("localhost", 8080)
        fun custom(host: String, port: Int): Config = Config(host, port)
    }
}

/**
 * Demonstrates infix member functions.
 *
 * The infix function `plus` is a member of [Point] and can be called as
 * `a plus b`. In C++ this transpiles to `a.plus(b)`.
 */
class Point(val x: Int, val y: Int) {
    infix fun plus(other: Point): Point = Point(this.x + other.x, this.y + other.y)
    fun describe(): String = "(${this.x},${this.y})"
}

/** Top-level infix extension function: `point scale factor`. */
infix fun Point.scale(factor: Int): Point = Point(this.x * factor, this.y * factor)

/**
 * Demonstrates val properties with explicit getters.
 *
 * [area] has a body-less backing field; [perimeter] is fully computed.
 * Both generate a `getXxx()` method in C++.
 */
class Rectangle(val width: Int, val height: Int) {
    val area: Int
        get() = this.width * this.height

    val perimeter: Int
        get() = 2 * (this.width + this.height)

    fun describeArea(): String = "area=${this.area}"
    fun describePerimeter(): String = "perimeter=${this.perimeter}"
}

fun demoCounter(): Int {
    val c = Counter()
    c.increment()
    c.increment()
    c.increment()
    return c.readCount()
}

fun demoProduct(): String {
    val p = Product("Widget", 42)
    return p.describe()
}

fun demoBox(): Int {
    val intBox = Box(99)
    val strBox = Box("hello")
    return intBox.get()
}

fun demoCompanion(): String {
    val cfg = Config.getDefault()
    val custom = Config.custom("example.com", 443)
    return "${cfg.host}:${cfg.port} / ${custom.host}:${custom.port}"
}

/** Demonstrates infix functions: member infix and top-level infix. */
fun demoInfix(): String {
    val a = Point(1, 2)
    val b = Point(3, 4)
    val sum = a plus b
    val scaled = a scale 3
    return "${sum.describe()} / ${scaled.describe()}"
}

/** Demonstrates val properties with explicit getters. */
fun demoGetProperties(): String {
    val r = Rectangle(3, 4)
    return "${r.describeArea()} ${r.describePerimeter()}"
}

