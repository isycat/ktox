package com.isycat.ktox.lua.probe

class Three {
    operator fun iterator(): Iterator<Int> = listOf(1, 2, 3).iterator()
}

fun caseOpIterator(): String {
    var s = ""
    for (v in Three()) s += v
    return s
}

