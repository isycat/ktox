package com.example

import com.example.features.demoAlso
import com.example.features.demoBox
import com.example.features.demoCompanion
import com.example.features.demoControlFlow
import com.example.features.demoCounter
import com.example.features.demoDoWhile
import com.example.features.demoEnum
import com.example.features.demoGetProperties
import com.example.features.demoImplicitReturn
import com.example.features.demoInfix
import com.example.features.demoInheritance
import com.example.features.demoNullable
import com.example.features.demoNullableString
import com.example.features.demoNullChain
import com.example.features.demoObject
import com.example.features.demoProduct
import com.example.features.demoRanges
import com.example.features.demoRun
import com.example.features.demoStringTemplate
import com.example.features.demoTakeIf
import com.example.features.demoWhen
import com.example.features.demoWhenBlock
import com.example.features.demoWhenExpression
import com.example.math.Calculator

/**
 * Entry point for the C++ transpilation example.
 *
 * Every supported language feature is exercised here so that
 * `./gradlew transpileKotlinToCpp` generates valid C++ headers demonstrating
 * the full range of supported Kotlin constructs.
 */
fun main() {
    // ---------- classes + methods ----------
    val calc = Calculator()
    println(calc.add(2, 3))
    println(calc.multiply(4, 5))
    println(calc.divide(10.0, 4.0))
    println(calc.isPositive(7))

    // ---------- inheritance ----------
    println(demoInheritance())

    // ---------- enum + object ----------
    println(demoEnum())
    println(demoObject())

    // ---------- when (value branches) ----------
    println(demoWhen(2))
    println(demoWhenExpression(-5))
    println(demoWhenExpression(7))
    println(demoWhenExpression(42))

    // ---------- when (block branches + implicit return) ----------
    println(demoWhenBlock(-3))
    println(demoWhenBlock(0))
    println(demoWhenBlock(5))

    // ---------- control flow ----------
    println(demoControlFlow())
    println(demoRanges())
    println(demoDoWhile())
    println(demoStringTemplate())

    // ---------- class features ----------
    println(demoCounter())
    println(demoProduct())
    println(demoBox())
    println(demoCompanion())

    // ---------- infix functions ----------
    println(demoInfix())

    // ---------- get properties ----------
    println(demoGetProperties())

    // ---------- implicit returns ----------
    println(demoImplicitReturn())

    // ---------- scope functions ----------
    println(demoAlso())
    println(demoRun())
    println(demoTakeIf())

    // ---------- nullable types ----------
    println(demoNullable())
    println(demoNullableString())
    println(demoNullChain())
}

