package conformance.collectionliteraltype.arowreadoutofalistofonelististhatrow

fun probe(): String {
    val rows = listOf(listOf(1, 2))
    val grid = mutableListOf(mutableListOf<Int>())
    grid[0].add(7)
    return "" + rows[0].size + "|" + rows[0][1] + "|" + grid.size + "|" + grid[0].size
}
