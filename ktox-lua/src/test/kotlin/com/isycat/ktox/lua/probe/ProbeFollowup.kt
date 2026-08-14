package com.isycat.ktox.lua.probe

class Vec(val x: Int, val y: Int) {
    operator fun compareTo(o: Vec): Int = (x * x + y * y) - (o.x * o.x + o.y * o.y)

    override fun toString(): String = "($x,$y)"
}

val String.firstCh: String get() = this.substring(0, 1)

fun caseAddTrailingLambdaNoLoop(): String {
    val fs = mutableListOf<() -> Int>()
    fs.add { 7 }
    fs.add { 8 }
    return "${fs.size}/${fs.joinToString(",") { it().toString() }}"
}

fun caseAddParenthesisedLambda(): String {
    val fs = mutableListOf<() -> Int>()
    fs.add({ 7 })
    return "${fs.size}/${fs.joinToString(",") { it().toString() }}"
}

fun caseAddNonLambdaValue(): String {
    val fs = mutableListOf<Int>()
    fs.add(7)
    return "${fs.size}/${fs.joinToString(",")}"
}

fun caseExtPropOnString(): String = "abc".firstCh

fun caseCompareToDiscriminating(): String = "${Vec(2, 0) > Vec(10, 0)}"

fun caseLocalFnDefaultConstant(): String {
    fun f(a: Int, b: Int = 4) = a * b
    return "${f(3)}/${f(3, 10)}"
}

fun caseLambdaInVarargListOf(): String {
    val fs: List<() -> Int> = listOf({ 1 }, { 2 })
    return fs.joinToString(",") { it().toString() }
}

