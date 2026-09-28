package conformance.inferredreceiverindex.adeclaredintarraystillindexesfromzero

fun probe(): String {
    val xs: IntArray = intArrayOf(7, 8)
    return xs[0].toString()
}
