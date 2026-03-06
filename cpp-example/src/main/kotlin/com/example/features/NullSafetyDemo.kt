package com.example.features

/**
 * Demonstrates nullable types and safe access.
 *
 * In C++, nullable Kotlin types (`T?`) map to `std::optional<T>`.
 * Safe calls (`?.`) become `ktox::safe_call` / `ktox::safe_get` helpers
 * from `ktox-lib.hpp`.
 */

fun demoNullable(): Int {
    var value: Int? = null
    if (1 > 0) value = 42
    val result = value ?: -1
    return result
}

fun demoNullableString(): String {
    val s: String? = "hello"
    val upper = s?.uppercase() ?: "none"
    return upper
}

fun demoNullChain(): String {
    val name: String? = "World"
    val greeting = name?.let { "Hello, $it!" } ?: "Hello, stranger!"
    return greeting
}
