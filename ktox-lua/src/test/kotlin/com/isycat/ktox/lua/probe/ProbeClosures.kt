package com.isycat.ktox.lua.probe

fun makeCounter(): () -> Int {
    var n = 0
    return {
        n += 1
        n
    }
}

fun caseLocalFn(): String {
    fun triple(x: Int) = x * 3
    return triple(4).toString()
}

fun caseLocalFnCapturesVal(): String {
    val base = 10
    fun add(x: Int) = x + base
    return add(5).toString()
}

fun caseLocalFnRecursive(): String {
    fun fib(n: Int): Int = if (n < 2) n else fib(n - 1) + fib(n - 2)
    return fib(10).toString()
}

fun caseLocalFnMutatesOuter(): String {
    var total = 0
    fun bump(x: Int) {
        total += x
    }
    bump(3)
    bump(4)
    return total.toString()
}

fun caseLocalFnDefaultArg(): String {
    fun f(a: Int, b: Int = a + 1) = a * b
    return "${f(3)}/${f(3, 10)}"
}

fun caseLocalFnNested(): String {
    fun outer(x: Int): Int {
        fun inner(y: Int) = y + 1
        return inner(x) * 2
    }
    return outer(3).toString()
}

fun caseClosureLoopCapturesLoopVar(): String {
    val fs = mutableListOf<() -> Int>()
    for (i in 1..3) {
        fs.add { i }
    }
    return fs.joinToString(",") { it().toString() }
}

fun caseClosureLoopCapturesLocal(): String {
    val fs = mutableListOf<() -> Int>()
    for (i in 1..3) {
        val v = i * 10
        fs.add { v }
    }
    return fs.joinToString(",") { it().toString() }
}

fun caseClosureLoopCapturesMutableOuter(): String {
    val fs = mutableListOf<() -> Int>()
    var acc = 0
    for (i in 1..3) {
        acc += i
        fs.add { acc }
    }
    return fs.joinToString(",") { it().toString() }
}

fun caseClosureMutableCounter(): String {
    var n = 0
    val bump = { n += 1 }
    bump()
    bump()
    bump()
    return n.toString()
}

fun caseClosureSharedVar(): String {
    var n = 0
    val inc = {
        n += 1
        n
    }
    val read = { n }
    inc()
    inc()
    return read().toString()
}

fun caseClosureFactoryIsolated(): String {
    val a = makeCounter()
    val b = makeCounter()
    a()
    a()
    b()
    return "${a()}/${b()}"
}

fun caseClosureCapturesParam(): String {
    fun make(k: Int): () -> Int = { k * 2 }
    return "${make(3)()}/${make(5)()}"
}

fun caseClosureWhileLoop(): String {
    val fs = mutableListOf<() -> Int>()
    var i = 0
    while (i < 3) {
        val snapshot = i
        fs.add { snapshot }
        i += 1
    }
    return fs.joinToString(",") { it().toString() }
}

