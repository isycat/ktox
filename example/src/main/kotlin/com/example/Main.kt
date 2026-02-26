package com.example

import com.example.math.Calculator
import com.example.features.demoCollections
import com.example.features.demoCollectionOperators
import com.example.features.demoCompanion
import com.example.features.demoCompoundAssignment
import com.example.features.demoControlFlow
import com.example.features.demoCounter
import com.example.features.demoCustomInfix
import com.example.features.demoDataClass
import com.example.features.demoDoWhile
import com.example.features.demoEnum
import com.example.features.demoExtensionFunction
import com.example.features.demoInheritance
import com.example.features.demoInvokeOperator
import com.example.features.demoMaps
import com.example.features.demoMatches
import com.example.features.demoNullSafety
import com.example.features.demoObject
import com.example.features.demoScopeFunctions
import com.example.features.demoSingleton
import com.example.features.demoStringTemplate
import com.example.features.demoTypeWhen
import com.example.features.demoVec2Operators
import com.example.features.demoWhen
import com.example.features.demoWhenV2
import com.example.features.demoWith

/**
 * Entry point for the example project.
 *
 * Every supported language feature is exercised on the run path so that
 * `./gradlew runLua` proves all generated Lua is valid and correct.
 */
fun main() {
    // ---------- classes + methods ----------
    println("Calculator()")
    val calc = Calculator()
    println(calc.add(2, 3))         // 5
    println(calc.multiply(4, 5))    // 20

    // ---------- inheritance ----------
    println("demoInheritance()")
    println(demoInheritance())      // Animal: Rex, Rex says: Woof!
    println("-----------------------")

    // ---------- enum + object ----------
    println("demoEnum()")
    println(demoEnum())             // RED
    println("demoObject()")
    println(demoObject())           // RED
    println("-----------------------")

    // ---------- when expression ----------
    println("demoWhen() & V2")
    println(demoWhen(2))            // two
    println(demoWhenV2(5))          // four-to-six
    println("-----------------------")

    // ---------- control flow (for/while/if-expr) ----------
    println("demoControlFlow()")
    println(demoControlFlow())      // 20
    println("-----------------------")

    // ---------- string template ----------
    println("demoStringTemplate()")
    println(demoStringTemplate())   // Running on Lua 5
    println("-----------------------")

    // ---------- null-safe chain (?. / ?:) ----------
    println("demoNullSafety()")
    println(demoNullSafety())       // -10
    println("-----------------------")

    // ---------- `also`, `let`, and `takeIf` scope functions ----------
    println("demoScopeFunctions()")
    println(demoScopeFunctions())   // 19
    println("-----------------------")

    // ---------- collection functions (map, filter, forEach, etc.) ----------
    println("demoCollections()")
    println(demoCollections())      // 22
    println("-----------------------")

    // ---------- map functions (mapOf, containsKey, mapValues, etc.) ----------
    println("demoMaps()")
    println(demoMaps())             // 67
    println("-----------------------")

    // ---------- operators (compound assignment, ++/--, unary, do-while) ----------
    println("demoCompoundAssignment()")
    println(demoCompoundAssignment())  // 24
    println("demoDoWhile()")
    println(demoDoWhile())             // 5
    println("-----------------------")

    // ---------- class features (body properties, getter, setter, type-when) ----------
    println("demoCounter()")
    println(demoCounter())             // 3
    println("demoTypeWhen")
    println(demoTypeWhen("hello"))     // string
    println(demoTypeWhen(42))          // number
    println(demoTypeWhen(true))        // boolean
    println("-----------------------")

    // ---------- operator overloads (Vec2: +, -, *, unary-, compareTo, toString) ----
    println("demoVec2Operators()")
    println(demoVec2Operators())       // 10
    println("demoInvokeOperator()")
    println(demoInvokeOperator())      // 21
    println("-----------------------")

    // ---------- extension function -------------------------------------------------
    println("demoExtensionFunction()")
    println(demoExtensionFunction())   // hello !
    println("-----------------------")

    // ---------- custom infix function -----------------------------------------------
    println("demoCustomInfix()")
    println(demoCustomInfix())         // 1
    println("-----------------------")

    // ---------- with() scope function -----------------------------------------------
    println("demoWith()")
    println(demoWith())                // 30
    println("-----------------------")

    // ---------- collection binary operators (+, -) ----------------------------------
    println("demoCollectionOperators()")
    println(demoCollectionOperators()) // 10
    println("-----------------------")

    // ---------- matches (dot and infix) ---------------------------------------------
    println("demoMatches()")
    println(demoMatches())             // 3
    println("-----------------------")

    // ---------- companion object + singleton + data class ───────────────────────
    println("demoCompanion()")
    println(demoCompanion())           // localhost:8080 / example.com:443
    println("demoSingleton()")
    println(demoSingleton())           // LOG[1]: start | LOG[2]: end
    println("demoDataClass()")
    println(demoDataClass())           // Vector2(x=1, y=2) / Vector2(x=3, y=2) / 3:2
    println("-----------------------")
}

