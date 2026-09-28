package conformance.collectionreference.plussortedreversedandtomutablelistleavethelisttheyreadalone

fun probe(): String {
    val xs = mutableListOf(3, 1, 2)
    val more = xs + 4
    val both = xs + listOf(5, 6)
    val sortedXs = xs.sorted()
    val backwards = xs.reversed()
    val copy = xs.toMutableList()
    copy.add(9)
    val byValue = xs.sortedBy { it }
    return "" + xs.size + "|" + xs[0] + "|" + more.size + "|" + both.size + "|" + sortedXs[0] + "|" +
        backwards[0] + "|" + copy.size + "|" + byValue[0]
}
