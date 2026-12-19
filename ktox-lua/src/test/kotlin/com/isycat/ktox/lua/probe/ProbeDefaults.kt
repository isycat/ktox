package com.isycat.ktox.lua.probe

fun defA(a: Int, b: Int = 10): Int = a + b

fun defB(a: Int, b: Int = a * 2): Int = a + b

fun defC(a: Int = 1, b: Int = 2, c: Int = 3): String = "$a-$b-$c"

fun defD(a: Int, b: Int = a + 1, c: Int = b + 1): String = "$a-$b-$c"

fun defE(name: String, greeting: String = "Hello, $name!"): String = greeting

fun defF(a: Int, b: Int? = null): String = "$a/$b"

fun varSum(vararg xs: Int): Int {
    var s = 0
    for (x in xs) s += x
    return s
}

fun varCount(vararg xs: String): Int = xs.size

fun varJoin(vararg xs: String): String = xs.joinToString("+")

fun varFirst(vararg xs: Int): Int = xs.first()

fun caseDefaultSimple(): String = "${defA(1)}/${defA(1, 2)}"

fun caseDefaultReadsParam(): String = defB(3).toString()

fun caseDefaultChain(): String = defD(5)

fun caseDefaultChainPartial(): String = defD(5, 20)

fun caseDefaultStringTemplate(): String = defE("Alice")

fun caseDefaultExplicitNull(): String = defF(1) + "|" + defF(1, 2)

fun caseNamedOutOfOrder(): String = defC(c = 9) + "|" + defC(b = 5, a = 4) + "|" + defC()

fun caseNamedSkipMiddle(): String = defC(a = 7, c = 8)

fun caseVararg(): String = "${varSum(1, 2, 3)}/${varSum()}/${varCount("a", "b")}"

fun caseVarargJoin(): String = varJoin("a", "b", "c")

fun caseVarargIndexed(): String = varFirst(9, 8, 7).toString()

fun caseSpread(): String {
    val arr = intArrayOf(1, 2, 3)
    return varSum(*arr).toString()
}

fun caseSpreadCount(): String {
    val arr = arrayOf("a", "b", "c")
    return varCount(*arr).toString()
}

fun caseSpreadMixed(): String {
    val arr = intArrayOf(4, 5)
    return varSum(1, *arr, 6).toString()
}

