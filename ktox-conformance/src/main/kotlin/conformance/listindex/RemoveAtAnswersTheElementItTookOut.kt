package conformance.listindex.removeatanswerstheelementittookout

fun probe(): String {
    val xs = mutableListOf("a", "b", "c")
    val taken = xs.removeAt(1)
    return taken + "|" + xs.size + "|" + xs.joinToString(",")
}
