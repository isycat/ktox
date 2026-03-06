package com.example.features

/**
 * Demonstrates class features:
 *   - Body properties with initializers
 *   - Member functions
 *   - Interfaces → pure-virtual C++ structs
 *   - Generic classes → C++ templates
 *   - Companion objects → static members
 *   - Data-like classes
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
        fun default(): Config = Config("localhost", 8080)
        fun custom(host: String, port: Int): Config = Config(host, port)
    }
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
    val cfg = Config.default()
    val custom = Config.custom("example.com", 443)
    return "${cfg.host}:${cfg.port} / ${custom.host}:${custom.port}"
}
