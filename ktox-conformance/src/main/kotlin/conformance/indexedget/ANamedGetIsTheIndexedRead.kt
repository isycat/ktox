package conformance.indexedget.anamedgetistheindexedread

class Grid(private val cells: List<Int>) {
    fun get(index: Int): Int = cells.get(index) * 10
}

private val computed get() = arrayOf(3, 1, 2)

private val words: List<String> get() = listOf("p", "q")

fun probe(): String {
    val arr = arrayOf(3, 1, 2)
    val list = listOf("x", "y")
    val ints = intArrayOf(7, 8, 9)
    val mutable = mutableListOf(4, 5)
    val map = mapOf("k" to 1)
    val text = "abc"
    val grid = Grid(listOf(1, 2))
    val outOfBounds =
        try {
            list.get(5)
        } catch (e: IndexOutOfBoundsException) {
            "oob"
        }
    return "" + arr.get(2) + list.get(0) + ints.get(1) + mutable.get(1) + map.get("k") + map.get("z") + text.get(1) +
        grid.get(1) + outOfBounds + (arr.get(0) + ints.get(0)) + computed.get(2) + words.get(1) + listOf(8, 9).get(1)
}
