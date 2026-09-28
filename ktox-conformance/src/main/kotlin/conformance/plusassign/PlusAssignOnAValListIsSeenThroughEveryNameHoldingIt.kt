package conformance.plusassign.plusassignonavallistisseenthrougheverynameholdingit

fun probe(): String {
    val xs = mutableListOf(1)
    val alias = xs
    xs += 2
    xs += 3
    xs -= 1
    return "" + xs.size + "|" + alias.size + "|" + alias.joinToString(",")
}
