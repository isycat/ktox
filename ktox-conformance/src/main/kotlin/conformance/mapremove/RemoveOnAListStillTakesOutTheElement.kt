package conformance.mapremove.removeonaliststilltakesouttheelement

fun probe(): String {
    val xs = mutableListOf(1, 2, 3, 2)
    val took = xs.remove(2)
    val nothing = xs.remove(9)
    return "" + took + "|" + nothing + "|" + xs.size + "|" + xs.joinToString(",")
}
