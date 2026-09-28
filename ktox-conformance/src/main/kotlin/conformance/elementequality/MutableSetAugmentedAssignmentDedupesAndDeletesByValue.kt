package conformance.elementequality.mutablesetaugmentedassignmentdedupesanddeletesbyvalue

data class P(val a: Int)

fun probe(): String {
    val s = mutableSetOf(P(1))
    s += P(1)
    val afterAdd = s.size
    s -= P(1)
    return "$afterAdd/${s.size}"
}
