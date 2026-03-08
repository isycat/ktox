package com.example.features

/**
 * Demonstrates Kotlin scope functions that the transpiler maps to `ktox::` free-function
 * templates in the generated C++:
 *
 *   `recv.also  { param -> body }` → `ktox::also(recv,  [&](auto param) { ... })`
 *   `recv.run   { body }` (standalone) → `ktox::run([&]() { ... })`
 *   `recv.takeIf { pred }` → `ktox::takeIf(recv, [&](auto it) { return pred; })`
 *
 * All scope functions are defined in `ktox-lib.hpp` inside the `ktox::` namespace.
 */

/**
 * Demonstrates `.also`:  runs a side-effecting block with the receiver, then
 * returns the receiver unchanged.
 *
 * C++ output:
 * ```cpp
 * std::string demoAlso() {
 *     auto n = 7;
 *     auto log = std::string{};
 *     ktox::also(n, [&](auto x) { return log = "x=" + ktox::toString(x) + ""; });
 *     return log;
 * }
 * ```
 */
fun demoAlso(): String {
    val n = 7
    var log = ""
    n.also { x -> log = "x=$x" }
    return log
}

/**
 * Demonstrates standalone `run { }`:  evaluates a block and returns its last
 * expression as the result (no receiver needed).
 *
 * C++ output uses `ktox::run([&]() { ... })`.
 */
fun demoRun(): String {
    return run {
        val label = "scope"
        "run: $label"
    }
}

/**
 * Demonstrates `.takeIf`:  returns the receiver wrapped in `std::optional` when
 * the predicate is true, or `std::nullopt` otherwise.  Combined with `?:` (elvis)
 * to unwrap with a default value.
 *
 * C++ output:
 * ```cpp
 * int32_t demoTakeIf() {
 *     auto positive = 5;
 *     return ktox::takeIf(positive, [&](auto n) { return n > 0; }).value_or(-1);
 * }
 * ```
 */
fun demoTakeIf(): Int {
    val positive = 5
    return positive.takeIf { n -> n > 0 } ?: -1
}
