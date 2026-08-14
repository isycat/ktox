package com.isycat.ktox.lua.probe

fun Int.doubled(): Int = this * 2

fun Int.quadImplicit(): Int = doubled().doubled()

fun Int.plusTimes(other: Int, factor: Int = 2): Int = (this + other) * factor

fun String.shout(): String = this.uppercase() + "!"

fun String?.orDash(): String = this ?: "-"

fun Int.recurseFact(): Int = if (this <= 1) 1 else this * (this - 1).recurseFact()

val Int.squared: Int get() = this * this

val String.firstChar: String get() = this.substring(0, 1)

class ExtBox(var v: Int)

var ExtBox.doubledV: Int
    get() = v * 2
    set(value) {
        v = value / 2
    }

class Cel(var c: Int)

var Cel.fahrenheit: Int
    get() = c * 2 + 30
    set(value) {
        c = (value - 30) / 2
    }

infix fun Int.pow(n: Int): Int {
    var r = 1
    for (i in 1..n) r *= this
    return r
}

infix fun String.glue(other: String): String = "$this~$other"

class Matcher(val needle: String) {
    infix fun holds(hay: String): Boolean = hay.contains(needle)

    infix fun combine(other: Matcher): String = needle + other.needle
}

fun caseExtFn(): String = "${3.doubled()}/${"hi".shout()}"

fun caseExtImplicitReceiver(): String = 3.quadImplicit().toString()

fun caseExtDefaultArg(): String = "${3.plusTimes(4)}/${3.plusTimes(4, 3)}"

fun caseExtNamedArg(): String = 3.plusTimes(factor = 5, other = 1).toString()

fun caseExtProp(): String = "${5.squared}/${"abc".firstChar}"

fun caseExtVarPropSet(): String {
    val b = ExtBox(10)
    val a = b.doubledV
    b.doubledV = 8
    return "$a/${b.v}"
}

fun caseExtVarPropCompound(): String {
    val c = Cel(10)
    c.fahrenheit += 20
    return "${c.c}"
}

fun caseExtNullable(): String {
    val s: String? = null
    return s.orDash() + "x".orDash()
}

fun caseExtRecursive(): String = 5.recurseFact().toString()

fun caseInfixExt(): String = "${2 pow 10}/${"a" glue "b"}"

fun caseInfixMemberPlainName(): String =
    "${Matcher("ell") holds "hello"}/${Matcher("zz") holds "hello"}"

fun caseInfixMemberObjectArg(): String = Matcher("a") combine Matcher("b")

fun caseInfixChained(): String = ("a" glue "b" glue "c")

fun caseExtInLambda(): String = listOf(1, 2, 3).map { it.doubled() }.joinToString(",")

