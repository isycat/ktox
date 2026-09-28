package conformance.languageshapes9.operatoroverloadinggetandsetwithtwoindicescontainsinvokeplus

class Grid(val w: Int, val h: Int) {
    private val cells = IntArray(w * h)

    operator fun get(x: Int, y: Int): Int = cells[y * w + x]

    operator fun set(x: Int, y: Int, v: Int) {
        cells[y * w + x] = v
    }

    operator fun contains(v: Int): Boolean = cells.contains(v)

    operator fun invoke(): Int = cells.sum()
}

class Money(val cents: Int) : Comparable<Money> {
    operator fun plus(o: Money): Money = Money(cents + o.cents)

    operator fun unaryMinus(): Money = Money(-cents)

    operator fun inc(): Money = Money(cents + 1)

    override fun compareTo(other: Money): Int = cents.compareTo(other.cents)

    operator fun component1(): Int = cents / 100

    operator fun component2(): Int = cents % 100

    override fun toString(): String = "$" + (cents / 100) + "." + (cents % 100)
}

class Tally {
    var total = 0

    operator fun plusAssign(n: Int) {
        total += n
    }
}

fun probe(): String {
    val g = Grid(3, 2)
    g[1, 1] = 5
    g[2, 0] = 4
    val has = 5 in g
    val sum = g()
    var m = Money(250)
    m++
    val neg = -m
    val bigger = Money(100) < Money(200)
    val (d, c) = Money(1234)
    val t = Tally()
    t += 3
    t += 4
    return "" + g[1, 1] + has + sum + "|" + m + neg.cents + bigger + d + c + "|" + t.total + (Money(5) + Money(7)).cents
}
