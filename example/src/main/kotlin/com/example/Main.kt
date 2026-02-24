package com.example

import com.example.math.Calculator
import com.example.features.demoCollections
import com.example.features.demoControlFlow
import com.example.features.demoEnum
import com.example.features.demoInheritance
import com.example.features.demoNullSafety
import com.example.features.demoObject
import com.example.features.demoScopeFunctions
import com.example.features.demoStringTemplate
import com.example.features.demoWhen
import com.example.features.demoWhenV2

/**
 * Entry point for the example project.
 *
 * Every supported language feature is exercised on the run path so that
 * `./gradlew runLua` proves all generated Lua is valid and correct.
 *
 * Expected output:
 *   5
 *   20
 *   Animal: Rex, Rex says: Woof!
 *   RED
 *   RED
 *   two
 *   20
 *   Running on Lua 5
 *   -10
 *   22
 */
fun main() {
    // ---------- classes + methods ----------
    val calc = Calculator()
    println(calc.add(2, 3))         // 5
    println(calc.multiply(4, 5))    // 20

    // ---------- inheritance ----------
    println(demoInheritance())      // Animal: Rex, Rex says: Woof!

    // ---------- enum + object ----------
    println(demoEnum())             // RED
    println(demoObject())           // RED

    // ---------- when expression ----------
    println(demoWhen(2))            // two
    println(demoWhenV2(5))            // four-to-six"

    // ---------- control flow (for/while/if-expr) ----------
    println(demoControlFlow())      // 20

    // ---------- string template ----------
    println(demoStringTemplate())   // Running on Lua 5

    // ---------- null-safe chain (?. / ?:) ----------
    println(demoNullSafety())       // 10

    // ---------- `also`, `let`, and `takeIf` scope functions ----------
    println(demoScopeFunctions())

    // ---------- collection functions (map, filter, forEach, etc.) ----------
    println(demoCollections())      // 22
}

