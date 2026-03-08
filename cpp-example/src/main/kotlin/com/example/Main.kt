package com.example

import com.example.features.demoAlso
import com.example.features.demoAnyAll
import com.example.features.demoApply
import com.example.features.demoBox
import com.example.features.demoCaseConversion
import com.example.features.demoCollectionSize
import com.example.features.demoCompanion
import com.example.features.demoControlFlow
import com.example.features.demoCounter
import com.example.features.demoDoWhile
import com.example.features.demoEnum
import com.example.features.demoFilter
import com.example.features.demoFirstLast
import com.example.features.demoForEach
import com.example.features.demoImplicitReturn
import com.example.features.demoImplicitReturnLambda
import com.example.features.demoInfix
import com.example.features.demoInheritance
import com.example.features.demoIsEmpty
import com.example.features.demoJoinToString
import com.example.features.demoLetChain
import com.example.features.demoLetTransform
import com.example.features.demoMap
import com.example.features.demoNullable
import com.example.features.demoNullableString
import com.example.features.demoNullChain
import com.example.features.demoObject
import com.example.features.demoProduct
import com.example.features.demoPropertyGetters
import com.example.features.demoPropertySetter
import com.example.features.demoRanges
import com.example.features.demoRepeat
import com.example.features.demoRun
import com.example.features.demoSortedReversed
import com.example.features.demoStringSplit
import com.example.features.demoStringChecks
import com.example.features.demoStringLength
import com.example.features.demoStringParsing
import com.example.features.demoStringReplace
import com.example.features.demoStringTemplate
import com.example.features.demoStringTrim
import com.example.features.demoTakeIf
import com.example.features.demoWhen
import com.example.features.demoWhenBlock
import com.example.features.demoWhenBlockStatement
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
    var calc = Calculator()
    println(calc.add(2, 3))
    println(calc.multiply(4, 5))
    println(calc.divide(10.0, 4.0))
    println(calc.isPositive(7))

    // ---------- inheritance ----------
    println(demoInheritance())

    // ---------- enum + object ----------
    println(demoEnum())
    println(demoObject())

    // ---------- when ----------
    println(demoWhen(2))
    println(demoWhenExpression(-5))
    println(demoWhenExpression(7))
    println(demoWhenExpression(42))

    // ---------- when with block bodies ----------
    println(demoWhenBlock(1))
    println(demoWhenBlock(3))
    println(demoWhenBlockStatement(0))
    println(demoWhenBlockStatement(5))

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

    // ---------- nullable types ----------
    println(demoNullable())
    println(demoNullableString())
    println(demoNullChain())

    // ---------- scope functions ----------
    println(demoLetTransform())
    println(demoLetChain())
    println(demoAlso())
    println(demoApply())
    println(demoRun())
    println(demoTakeIf())
    println(demoRepeat())

    // ---------- string operations ----------
    println(demoStringLength())
    println(demoCaseConversion())
    println(demoStringTrim())
    println(demoStringChecks())
    println(demoStringReplace())
    println(demoStringSplit())
    println(demoStringParsing())

    // ---------- collection operations ----------
    println(demoForEach())
    println(demoMap())
    println(demoFilter())
    println(demoAnyAll())
    println(demoFirstLast())
    println(demoIsEmpty())
    println(demoSortedReversed())
    println(demoJoinToString())
    println(demoCollectionSize())

    // ---------- infix functions ----------
    println(demoInfix())

    // ---------- properties with getters ----------
    println(demoPropertyGetters())
    println(demoPropertySetter())

    // ---------- implicit returns ----------
    println(demoImplicitReturn())
    println(demoImplicitReturnLambda())
}
