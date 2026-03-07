package com.example.features

/**
 * Demonstrates nullable types and safe access.
 *
 * In C++, nullable Kotlin types (`T?`) map to `std::optional<T>`.
 * The `?:` Elvis operator maps to `.value_or(default)`.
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
    return s ?: "none"
}

fun demoNullChain(): Int {
    val x: Int? = 5
    val result = x ?: 0
    return result * 2
}
