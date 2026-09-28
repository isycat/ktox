package conformance.languageshapes7.operatoroverloadsindexgetandsetinvokecontainsiteratorunarymi

class Grid(val w: Int, val h: Int) {
    private val cells = IntArray(w * h)
    operator fun get(x: Int, y: Int): Int = cells[y * w + x]
    operator fun set(x: Int, y: Int, v: Int) {
        cells[y * w + x] = v
    }
    operator fun contains(v: Int): Boolean = cells.contains(v)
    operator fun invoke(x: Int): Int = get(x, 0)
    operator fun iterator(): Iterator<Int> = cells.toList().iterator()
    operator fun unaryMinus(): Grid {
        val g = Grid(w, h)
        for (i in cells.indices) g.cells[i] = -cells[i]
        return g
    }
    operator fun times(k: Int): Grid {
        val g = Grid(w, h)
        for (i in cells.indices) g.cells[i] = cells[i] * k
        return g
    }
    operator fun plus(other: Grid): Grid {
        val g = Grid(w, h)
        for (i in cells.indices) g.cells[i] = cells[i] + other.cells[i]
        return g
    }
    fun total(): Int = cells.sum()
}

fun probe(): String {
    val g = Grid(2, 2)
    g[0, 0] = 1
    g[1, 1] = 4
    g[1, 0] = 2
    val neg = -g
    val scaled = g * 3
    val sum = g + scaled
    var walked = ""
    for (v in g) walked += v
    return "" + g[1, 1] + g(1) + "|" + (4 in g) + (7 in g) + "|" + neg.total() + scaled.total() + sum.total() + "|" + walked + "|" + neg[1, 1] + sum[1, 0]
}
