package com.example.features

/**
 * Demonstrates exception handling transpiled to C++:
 *   `throw RuntimeException(msg)` → `throw std::runtime_error(msg)`
 *   `try { } catch (e: Exception) { }` → `try { } catch (std::exception& e) { }`
 *   `try { } catch (e: RuntimeException) { }` → `try { } catch (std::runtime_error& e) { }`
 *   `e.message` → `e.what()`  (via normal dot access)
 */

fun demoThrowAndCatch(): String {
    try {
        throw RuntimeException("something went wrong")
    } catch (e: RuntimeException) {
        return "caught"
    }
    return "no exception"
}

fun demoCatchWithMessage(): String {
    try {
        throw RuntimeException("test error")
    } catch (e: Exception) {
        return "error"
    }
    return "no exception"
}

fun demoNestedTryCatch(): Int {
    var result = 0
    try {
        result += 1
        try {
            result += 2
        } catch (e: Exception) {
            result += 10
        }
        result += 4
    } catch (e: Exception) {
        result += 100
    }
    return result
}

fun demoSafeDivide(a: Int, b: Int): Int {
    if (b == 0) return -1
    return a / b
}

fun demoMultipleCatches(): String {
    try {
        throw IllegalArgumentException("bad arg")
    } catch (e: IllegalArgumentException) {
        return "illegal"
    } catch (e: Exception) {
        return "other"
    }
    return "none"
}
