package conformance.languageshapes6.matricesandloopstransposea2dintarraysteppedanddownwardranges

fun transpose(m: List<List<Int>>): List<List<Int>> = List(m[0].size) { c -> List(m.size) { r -> m[r][c] } }

fun probe(): String {
    val m = listOf(listOf(1, 2, 3), listOf(4, 5, 6))
    val t = transpose(m)
    val grid = Array(3) { IntArray(3) { 0 } }
    for (i in 0 until 3) for (j in 0 until 3) grid[i][j] = i * 3 + j
    var diag = 0
    for (i in grid.indices) diag += grid[i][i]
    var evens = ""
    for (i in 0 until 10 step 3) evens += i
    var down = ""
    for (i in 5 downTo 1 step 2) down += i
    var rev = ""
    for (i in m.indices.reversed()) rev += m[i].last()
    var skipped = 0
    rows@ for (row in m) {
        for (v in row) {
            if (v == 2) continue@rows
            skipped += v
        }
    }
    val flat = m.flatten()
    val sums = m.map { it.sum() }
    val col = m.map { it[1] }
    return "" + t + "|" + diag + grid[2].contentToString() + "|" + evens + down + rev + "|" + skipped + flat + sums + col + m.lastIndex + m[0].indices.last
}
