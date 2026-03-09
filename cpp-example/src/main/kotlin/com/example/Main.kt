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
import com.example.features.demoFlatMap
import com.example.features.demoZip
import com.example.features.demoTakeDrop
import com.example.features.demoTakeDropWhile
import com.example.features.demoDistinct
import com.example.features.demoSum
import com.example.features.demoSumOf
import com.example.features.demoFold
import com.example.features.demoReduce
import com.example.features.demoForEachIndexed
import com.example.features.demoMapIndexed
import com.example.features.demoFilterIndexed
import com.example.features.demoGroupBy
import com.example.features.demoAssociateBy
import com.example.features.demoSortedBy
import com.example.features.demoSortedByDescending
import com.example.features.demoMinMaxByOrNull
import com.example.features.demoFlatten
import com.example.features.demoConcat
import com.example.features.demoBuildMap
import com.example.features.demoMapLiteral
import com.example.features.demoMapAccess
import com.example.features.demoContainsKey
import com.example.features.demoGetOrDefault
import com.example.features.demoMapIsEmpty
import com.example.features.demoMapSize
import com.example.features.demoMapKeys
import com.example.features.demoMapValues
import com.example.features.demoMapValuesTransform
import com.example.features.demoFilterKeys
import com.example.features.demoFilterValues
import com.example.features.demoForEachMap
import com.example.features.demoPairsToMap
import com.example.features.demoThrowAndCatch
import com.example.features.demoCatchWithMessage
import com.example.features.demoNestedTryCatch
import com.example.features.demoSafeDivide
import com.example.features.demoMultipleCatches
import com.example.features.demoIsBlank
import com.example.features.demoPadStart
import com.example.features.demoPadEnd
import com.example.features.demoRemovePrefixSuffix
import com.example.features.demoRepeatString
import com.example.features.demoLines
import com.example.features.demoContains
import com.example.features.demoSubstring
import com.example.features.demoIndexOf
import com.example.features.demoReversedString
import com.example.features.demoTrimStartEnd
import com.example.features.demoPair
import com.example.features.demoWith
import com.example.features.demoNewTakeUnless
import com.example.features.demoLastOrNull
import com.example.features.demoReversed
import com.example.features.demoSortedWith
import com.example.features.demoMultiInterface
import com.example.features.demoCar
import com.example.features.demoInvoke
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

    // ---------- basic collection operations ----------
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

    // ---------- advanced collection operations ----------
    println(demoFlatMap())
    println(demoZip())
    println(demoTakeDrop())
    println(demoTakeDropWhile())
    println(demoDistinct())
    println(demoSum())
    println(demoSumOf())
    println(demoFold())
    println(demoReduce())
    println(demoForEachIndexed())
    println(demoMapIndexed())
    println(demoFilterIndexed())
    println(demoGroupBy())
    println(demoAssociateBy())
    println(demoSortedBy())
    println(demoSortedByDescending())
    println(demoMinMaxByOrNull())
    println(demoFlatten())
    println(demoConcat())

    // ---------- map operations ----------
    println(demoBuildMap())
    println(demoMapLiteral())
    println(demoMapAccess())
    println(demoContainsKey())
    println(demoGetOrDefault())
    println(demoMapIsEmpty())
    println(demoMapSize())
    println(demoMapKeys())
    println(demoMapValues())
    println(demoMapValuesTransform())
    println(demoFilterKeys())
    println(demoFilterValues())
    println(demoForEachMap())
    println(demoPairsToMap())

    // ---------- exception handling ----------
    println(demoThrowAndCatch())
    println(demoCatchWithMessage())
    println(demoNestedTryCatch())
    println(demoSafeDivide(10, 2))
    println(demoMultipleCatches())

    // ---------- additional string operations ----------
    println(demoIsBlank())
    println(demoPadStart())
    println(demoPadEnd())
    println(demoRemovePrefixSuffix())
    println(demoRepeatString())
    println(demoLines())
    println(demoContains())
    println(demoSubstring())
    println(demoIndexOf())
    println(demoReversedString())
    println(demoTrimStartEnd())
    println(demoPair())
    println(demoWith())

    // ---------- new features: takeUnless, lastOrNull{}, reversed, sortedWith, multi-interface, super, invoke ----------
    println(demoNewTakeUnless())
    println(demoLastOrNull())
    println(demoReversed())
    println(demoSortedWith())
    println(demoMultiInterface())
    println(demoCar())
    println(demoInvoke())
}
