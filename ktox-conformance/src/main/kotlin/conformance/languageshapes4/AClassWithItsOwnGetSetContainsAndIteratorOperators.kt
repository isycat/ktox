package conformance.languageshapes4.aclasswithitsowngetsetcontainsanditeratoroperators

class Grid(val w: Int, val h: Int) {
    private val cells = IntArray(w * h)

    operator fun get(x: Int, y: Int): Int = cells[y * w + x]

    operator fun set(x: Int, y: Int, v: Int) {
        cells[y * w + x] = v
    }

    operator fun contains(p: Pair<Int, Int>): Boolean = p.first in 0 until w && p.second in 0 until h

    operator fun iterator(): Iterator<Int> = cells.toList().iterator()
}

fun probe(): String {
    val g = Grid(3, 2)
    g[1, 0] = 5
    g[2, 1] = 7
    var sum = 0
    for (v in g) sum += v
    return "" + g[1, 0] + g[0, 0] + "|" + ((1 to 1) in g) + ((3 to 0) in g) + ((0 to 2) !in g) + "|" + sum
}
