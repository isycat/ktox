package com.isycat.ktox.lua.probe

class V2(val x: Int, val y: Int) {
    operator fun plus(o: V2): V2 = V2(x + o.x, y + o.y)

    operator fun minus(o: V2): V2 = V2(x - o.x, y - o.y)

    operator fun times(k: Int): V2 = V2(x * k, y * k)

    operator fun unaryMinus(): V2 = V2(-x, -y)

    operator fun get(i: Int): Int = if (i == 0) x else y

    operator fun compareTo(o: V2): Int = (x * x + y * y) - (o.x * o.x + o.y * o.y)

    operator fun contains(v: Int): Boolean = v == x || v == y

    operator fun invoke(k: Int): Int = x * k + y

    operator fun component1(): Int = x

    operator fun component2(): Int = y

    override fun toString(): String = "($x,$y)"
}

class Counter {
    var n: Int = 0

    operator fun inc(): Counter {
        val c = Counter()
        c.n = n + 1
        return c
    }

    operator fun plusAssign(k: Int) {
        n += k
    }

    operator fun set(
        i: Int,
        v: Int,
    ) {
        n = i * 100 + v
    }
}

operator fun String.times(k: Int): String {
    var s = ""
    for (i in 1..k) s += this
    return s
}

fun caseOpPlus(): String = (V2(1, 2) + V2(3, 4)).toString()

fun caseOpMinusTimes(): String = "${V2(5, 5) - V2(1, 2)}/${V2(1, 2) * 3}"

fun caseOpUnaryMinus(): String = (-V2(1, 2)).toString()

fun caseOpGet(): String = "${V2(7, 8)[0]}${V2(7, 8)[1]}"

fun caseOpCompare(): String = "${V2(3, 4) > V2(1, 1)}/${V2(0, 1) < V2(1, 1)}/${V2(1, 1) >= V2(1, 1)}"

fun caseOpContains(): String = "${5 in V2(5, 6)}/${9 in V2(5, 6)}/${9 !in V2(5, 6)}"

fun caseOpInvoke(): String = V2(2, 3)(10).toString()

fun caseOpDestructure(): String {
    val (a, b) = V2(4, 9)
    return "$a:$b"
}

fun caseOpIncrement(): String {
    var c = Counter()
    c++
    c++
    return c.n.toString()
}

fun caseOpPlusAssign(): String {
    val c = Counter()
    c += 5
    c += 2
    return c.n.toString()
}

fun caseOpSet(): String {
    val c = Counter()
    c[3] = 4
    return c.n.toString()
}

fun caseOpExtensionTimes(): String = ("ab" * 3)

fun caseOpChained(): String = (V2(1, 1) + V2(2, 2) + V2(3, 3)).toString()

fun caseOpEqualsData(): String {
    val a = V2(1, 2)
    val b = V2(1, 2)
    return "${a == b}"
}

