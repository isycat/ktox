package conformance.keywordmember.keywordnamedlocalsandparametersarerenamedconsistently

fun localShapes(end: Int): String {
    val then = end + 1
    val (or, and) = Pair(then, end)
    return "" + then + "," + listOf(1, 2).map { until -> until + or }.joinToString("|") + "," + and
}

fun probe(): String = localShapes(4)
