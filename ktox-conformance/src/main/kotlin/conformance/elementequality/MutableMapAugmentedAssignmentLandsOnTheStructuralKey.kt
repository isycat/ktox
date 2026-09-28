package conformance.elementequality.mutablemapaugmentedassignmentlandsonthestructuralkey

data class P(val a: Int)

fun probe(): String {
    val m = mutableMapOf(P(1) to 1)
    m += P(1) to 2
    val merged = "${m.size}:${m[P(1)]}"
    m -= P(1)
    return "$merged/${m.size}"
}
