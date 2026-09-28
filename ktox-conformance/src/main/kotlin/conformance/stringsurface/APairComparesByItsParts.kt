package conformance.stringsurface.apaircomparesbyitsparts

fun probe(): String {
    val p = Pair("a", 1)
    val same = p == Pair("a", 1)
    val other = p != Pair("a", 2)
    val nested = listOf(Pair(1, 2)) == listOf(Pair(1, 2))
    val found = listOf(Pair("x", 1), Pair("y", 2)).indexOf(Pair("y", 2))
    val contains = listOf(Pair(1, 1)).contains(Pair(1, 1))
    val infix = ("a" to 1) == p
    val zipped = listOf(1, 2).zip(listOf("a", "b")).contains(Pair(2, "b"))
    val parted = listOf(1, 2, 3).partition { it > 1 } == Pair(listOf(2, 3), listOf(1))
    val printed = listOf(Pair(1, "x")).toString() + "|" + (2 to 3).toString()
    val distinct = listOf(Pair(1, 1), Pair(1, 1), Pair(1, 2)).distinct().size
    val parts = p.first + p.second + "|" + (p.component1() + p.component2())
    return "${same}|${other}|${nested}|${found}|${contains}|${infix}|${zipped}|${parted}|${printed}|${distinct}|${parts}"
}
