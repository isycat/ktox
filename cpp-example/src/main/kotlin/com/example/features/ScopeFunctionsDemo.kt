package com.example.features

/**
 * Demonstrates Kotlin scope functions transpiled to C++:
 *   - `let`     → `ktox::let(receiver, [&](auto& it) { return ...; })`
 *   - `also`    → `ktox::also(receiver, [&](auto& it) { ...; })`
 *   - `apply`   → `ktox::apply(receiver, [&](auto& self) { ...; })`
 *   - `run`     → `ktox::run([&]() { return ...; })`
 *   - `takeIf`  → `ktox::takeIf(receiver, [&](auto& it) { return ...; })`
 *   - `repeat`  → `ktox::repeat(n, [&](int32_t __i) { ...; })`
 */

fun demoLetTransform(): Int {
    val message = "hello world"
    val wordCount = message.let { it.length }
    return wordCount
}

fun demoLetChain(): String {
    val trimmed = "  hello  ".let { it.trim() }
    val upper = trimmed.let { it.uppercase() }
    return upper
}

fun demoAlso(): Int {
    var sideEffect = 0
    var value = 42
    value.also { sideEffect = it + 1 }
    return value + sideEffect
}

fun demoApply(): Int {
    var result = 0
    val n = 10
    n.apply { result = 15 }
    return result
}

fun demoRun(): Int {
    val x = 3
    val y = 4
    return run { x * x + y * y }
}

fun demoTakeIf(): Boolean {
    val n = 5
    val positive = n.takeIf { it > 0 }
    return positive != null
}

fun demoRepeat(): Int {
    var count = 0
    repeat(5) {
        count++
    }
    return count
}
