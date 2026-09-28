package conformance.languageshapes2.agenericfunctionwithacomparablebound

fun <T : Comparable<T>> largest(items: List<T>): T {
    var best = items[0]
    for (item in items) if (item > best) best = item
    return best
}

fun probe(): String = "" + largest(listOf(3, 9, 4)) + "|" + largest(listOf("pear", "apple", "zoo")) + "|" + largest(listOf(1.5, 0.5))
