package conformance.addallputall.addallappendseveryelementofatemporaryandofanamedlist

fun probe(): String {
    val xs = mutableListOf(1)
    xs.addAll(listOf(2, 3))
    val more = listOf(4, 5)
    xs.addAll(more)
    return "" + xs.size + "|" + xs.joinToString(",")
}
