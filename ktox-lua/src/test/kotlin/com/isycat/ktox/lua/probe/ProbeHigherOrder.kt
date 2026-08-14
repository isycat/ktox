package com.isycat.ktox.lua.probe

inline fun myEach(
    xs: List<Int>,
    body: (Int) -> Unit,
) {
    for (x in xs) body(x)
}

inline fun runTwice(body: () -> Int): Int = body() + body()

fun makeAdder(k: Int): (Int) -> Int = { it + k }

fun applyTwice(
    f: (Int) -> Int,
    v: Int,
): Int = f(f(v))

fun <T, R> myMap(
    xs: List<T>,
    f: (T) -> R,
): List<R> {
    val out = mutableListOf<R>()
    for (x in xs) out.add(f(x))
    return out
}

fun findViaInline(xs: List<Int>): String {
    myEach(xs) { if (it > 2) return "hit=$it" }
    return "none"
}

fun findViaInlineNoHit(xs: List<Int>): String {
    myEach(xs) { if (it > 99) return "hit=$it" }
    return "none"
}

fun caseInlineNonLocalReturn(): String = findViaInline(listOf(1, 2, 3, 4))

fun caseInlineNonLocalReturnMiss(): String = findViaInlineNoHit(listOf(1, 2, 3, 4))

fun caseLabeledReturn(): String {
    var s = ""
    listOf(1, 2, 3, 4).forEach {
        if (it == 3) return@forEach
        s += it
    }
    return s
}

fun caseInlineRunTwice(): String {
    var n = 0
    val total =
        runTwice {
            n += 1
            n
        }
    return "$total/$n"
}

fun caseReturnsFunction(): String = makeAdder(5)(3).toString()

fun caseApplyTwice(): String = applyTwice({ it + 1 }, 10).toString()

fun caseTrailingLambdaFold(): String = listOf(1, 2, 3).fold("") { acc, v -> acc + v }

fun caseGenericHof(): String = myMap(listOf(1, 2, 3)) { it * 3 }.joinToString(",")

fun caseHofDefaultLambdaParam(): String {
    fun g(
        v: Int,
        f: (Int) -> Int = { it * 2 },
    ): Int = f(v)
    return "${g(5)}/${g(5) { it + 1 }}"
}

fun caseLambdaStoredAndCalled(): String {
    val ops: List<(Int) -> Int> = listOf({ it + 1 }, { it * 2 }, { it - 3 })
    var v = 10
    for (op in ops) v = op(v)
    return v.toString()
}

fun caseHigherOrderReturningHigherOrder(): String {
    fun outer(a: Int): (Int) -> (Int) -> Int = { b -> { c -> a + b + c } }
    return outer(1)(2)(3).toString()
}

fun caseFunctionTypeParamNamed(): String {
    fun h(
        prefix: String = ">",
        f: (Int) -> Int,
    ): String = prefix + f(4)
    return h(f = { it * 5 })
}

fun caseLambdaWithTwoParamsNamed(): String {
    fun k(
        f: (Int, Int) -> Int,
        a: Int = 2,
        b: Int = 3,
    ): Int = f(a, b)
    return "${k({ p, q -> p * q })}/${k({ p, q -> p * q }, b = 10)}"
}

