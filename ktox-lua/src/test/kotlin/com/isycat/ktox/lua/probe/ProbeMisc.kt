package com.isycat.ktox.lua.probe

class Holder(val n: Int)

fun caseNullInStringTemplate(): String {
    val x: Int? = null
    return "x=$x"
}

fun caseNullToString(): String {
    val x: Int? = null
    return x.toString()
}

fun caseSafeCallLetReturningFalse(): String {
    val h: Holder? = Holder(1)
    val r: Boolean? = h?.let { it.n > 5 }
    return r.toString()
}

fun caseSafeCallLetReturningTrue(): String {
    val h: Holder? = Holder(9)
    val r: Boolean? = h?.let { it.n > 5 }
    return r.toString()
}

fun caseSafeCallLetReturningZero(): String {
    val h: Holder? = Holder(1)
    val r: Int? = h?.let { it.n - 1 }
    return r.toString()
}

fun caseSafeCallRunReturningFalse(): String {
    val h: Holder? = Holder(1)
    val r: Boolean? = h?.run { n > 5 }
    return r.toString()
}

fun caseTakeIfElvisFalse(): String {
    val v = false
    val r = v.takeIf { !it } ?: true
    return r.toString()
}

