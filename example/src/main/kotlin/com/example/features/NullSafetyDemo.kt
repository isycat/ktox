package com.example.features

import com.example.math.Calculator

/**
 * Demonstrates null-safe chain desugaring (`?.` and `?:`).
 *
 * Each `?.` step becomes a `do...end` block with `local __tN` temporaries:
 *   - receiver evaluated once into `__t0`
 *   - each step: `local __tN = (__t{N-1} ~= nil) and <access> or nil`
 *   - Elvis (`?:`) adds an `if __tFinal ~= nil then … else … end`
 *
 * `demoNullSafety()` is a global function accessible from Main.lua after
 * `require("features/NullSafetyDemo")`.
 */
class NullSafetyDemo

fun demoNullSafety(): Int {
    var calc: Calculator? = null
    if (1 > 0.0) calc = Calculator()
    // calc is not nil → __t0:add(3, 7) == 10, Elvis default never taken
    val testMe = { calc?.add(3, 7) ?: -1 }
    val resultA = testMe()
    calc = null
    val resultB = testMe()
    return resultA * resultB
}
