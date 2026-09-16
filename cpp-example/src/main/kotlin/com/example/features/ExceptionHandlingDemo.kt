package com.example.features

/**
 * Demonstrates exception handling transpiled to C++:
 *   `throw RuntimeException(msg)` → `throw ktox::RuntimeException(msg)`
 *   `try { } catch (e: Exception) { }` → `try { } catch (ktox::Exception& e) { }`
 *   `try { } catch (e: RuntimeException) { }` → `try { } catch (ktox::RuntimeException& e) { }`
 *   `e.message` → `e.what()`  (via normal dot access)
 *   `try { } finally { }` → RAII ktox::ScopeGuard wrapping the body
 *   `try { } catch { } finally { }` → RAII ktox::ScopeGuard wrapping the try/catch
 *
 * Kotlin's exceptions are classes of ktox's own, deriving along Kotlin's hierarchy, rather than the C++ standard
 * exceptions they used to map onto: two Kotlin types that share one C++ type are ONE catch clause, so a clause took
 * exceptions it must not.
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

fun demoExceptionMessage(): String {
    try {
        throw IllegalArgumentException("bad input")
    } catch (e: IllegalArgumentException) {
        val msg = e.message
        return "caught: $msg"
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

fun demoSafeDivide(
    a: Int,
    b: Int,
): Int {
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

fun demoTryFinally(): Int {
    var result = 0
    try {
        result = 1
    } finally {
        result += 10
    }
    return result
}

fun demoTryCatchFinally(): String {
    var status = "start"
    try {
        status = "try"
        throw RuntimeException("oops")
    } catch (e: RuntimeException) {
        status = "caught"
    } finally {
        status += "-done"
    }
    return status
}
