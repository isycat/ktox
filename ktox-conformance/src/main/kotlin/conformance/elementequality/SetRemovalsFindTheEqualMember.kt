package conformance.elementequality.setremovalsfindtheequalmember

data class P(val a: Int)

fun probe(): String {
    val s = mutableSetOf(P(1), P(2), P(3))
    val removed = s.remove(P(1))
    val removedAll = s.removeAll(listOf(P(2)))
    val retained = s.retainAll(listOf(P(9)))
    return "$removed/$removedAll/$retained/${s.size}"
}
