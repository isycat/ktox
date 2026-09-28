package conformance.elementequality.anindexedwritelandsontheexistingstructuralkey

data class P(val a: Int)

fun probe(): String {
    val m = mutableMapOf<P, Int>()
    m[P(1)] = 1
    m[P(1)] = 2
    return "${m.size}:${m[P(1)]}"
}
