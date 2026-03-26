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
        count++
        return count
    }

    fun reset() {
        count = 0
    }

    fun readCount(): Int = count
}

/** Interface → C++ pure-virtual struct. */
interface Describable {
    fun describe(): String
}

/** Class implementing an interface. */
class Product(
    val name: String,
    val price: Int,
) : Describable {
    override fun describe(): String = "$name: $price"
}

/** Generic container — transpiles to a C++ `template <typename T> struct Box`. */
class Box<T>(
    val value: T,
) {
    fun get(): T = value
}

/** Class with a companion object providing factory methods. */
class Config(
    val host: String,
    val port: Int,
) {
    companion object {
        val DEFAULT_PORT = 8080

        fun defaultConfig(): Config = Config("localhost", 8080)

        fun custom(
            host: String,
            port: Int,
        ): Config = Config(host, port)
    }
}

fun demoCounter(): Int {
    var c = Counter()
    c.increment()
    c.increment()
    c.increment()
    return c.readCount()
}

fun demoProduct(): String {
    var p = Product("Widget", 42)
    return p.describe()
}

fun demoBox(): Int {
    var intBox = Box(99)
    val strBox = Box("hello")
    return intBox.get()
}

fun demoCompanion(): String {
    val cfg = Config.defaultConfig()
    val custom = Config.custom("example.com", 443)
    return "${cfg.host}:${cfg.port} / ${custom.host}:${custom.port}"
}
