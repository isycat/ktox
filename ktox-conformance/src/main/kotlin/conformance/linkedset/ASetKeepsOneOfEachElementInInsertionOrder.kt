package conformance.linkedset.asetkeepsoneofeachelementininsertionorder

fun probe(): String {
    val dup = setOf(1, 1, 2)
    val declared: Set<Int> = setOf(1, 1, 2)
    var order = ""
    for (x in setOf(30, 10, 20, 10)) order = order + x + ","
    val fromList = listOf(3, 1, 3).toSet()
    var fromListOrder = ""
    for (x in fromList) fromListOrder = fromListOrder + x + ","
    val words = setOf("b", "a", "b")
    val same = setOf(1, 2) == setOf(2, 1)
    val three = 3 in fromList
    return "" + dup.size + "|" + declared.size + "|" + order + "|" + fromListOrder + "|" + words.size + "|" + three + "|" + same
}
