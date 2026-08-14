package com.isycat.ktox.lua.probe

fun findFirstEven(xs: List<Int>): String {
    xs.forEach { if (it % 2 == 0) return "even=$it" }
    return "none"
}

fun caseForEachNonLocalReturn(): String = findFirstEven(listOf(1, 3, 6, 8))

