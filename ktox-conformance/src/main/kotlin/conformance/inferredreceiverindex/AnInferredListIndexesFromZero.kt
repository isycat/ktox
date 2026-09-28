package conformance.inferredreceiverindex.aninferredlistindexesfromzero

fun probe(): String {
    val xs = listOf("a", "b")
    return xs[0] + xs[1]
}
