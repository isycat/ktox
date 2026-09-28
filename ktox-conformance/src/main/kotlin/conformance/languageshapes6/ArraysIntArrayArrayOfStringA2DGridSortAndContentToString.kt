package conformance.languageshapes6.arraysintarrayarrayofstringa2dgridsortandcontenttostring

fun probe(): String {
    val a = IntArray(4) { it * it }
    val names = arrayOf("b", "c", "a")
    names.sort()
    val grid = Array(2) { IntArray(3) { 0 } }
    grid[1][2] = 7
    var total = 0
    for (i in a.indices) total += a[i]
    val sorted = intArrayOf(3, 1, 2).sortedArray()
    return "" + a.size + "," + total + "," + a.contentToString() + "|" + names.joinToString("") + "," + names.size + "|" + grid[1][2] + grid[0][0] + grid.size + "|" + sorted.contentToString() + "," + a.last() + a.first() + "," + (5 in a)
}
