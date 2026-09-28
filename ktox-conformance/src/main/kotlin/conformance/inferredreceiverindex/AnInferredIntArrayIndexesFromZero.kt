package conformance.inferredreceiverindex.aninferredintarrayindexesfromzero

fun probe(): String {
    val xs = intArrayOf(7, 8)
    return xs[0].toString() + "," + xs[1].toString()
}
