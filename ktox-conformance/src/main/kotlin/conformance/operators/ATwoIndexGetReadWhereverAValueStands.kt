package conformance.operators.atwoindexgetreadwhereveravaluestands

// A member `operator fun get(x, y)` read in a file with a package: lua read `g[1][0]`, the one-index read of a
// table, because it matched the operator's class by its simple name.
class Grid(private val w: Int) {
    private val cells = IntArray(w * w)

    operator fun get(x: Int, y: Int): Int = cells[y * w + x]

    operator fun set(x: Int, y: Int, v: Int) {
        cells[y * w + x] = v
    }
}

fun twice(n: Int): Int = n * 2

fun probe(): String {
    val g = Grid(3)
    g[1, 0] = 5
    g[2, 2] = 1
    g[0, 1] = g[1, 0] + 1
    val nested = g[g[2, 2], 0]
    val argument = twice(g[0, 1])
    val list = listOf(g[1, 0], g[2, 2])
    return "${g[1, 0]}|$nested|$argument|$list|" + g[0, 1] + "|" + (if (g[2, 2] > 0) "set" else "unset")
}
