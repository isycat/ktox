package conformance.elementequality.setalgebracomparesbyvalueinbothspellings

data class P(val a: Int)

fun probe(): String {
    val dotted = listOf(P(1), P(2)).intersect(listOf(P(2), P(3))).size
    val infixed = (setOf(P(1), P(2)) intersect setOf(P(2), P(3))).size
    val united = (setOf(P(1)) union setOf(P(1))).size
    val subtracted = (setOf(P(1), P(2)) subtract setOf(P(2))).size
    return "$dotted/$infixed/$united/$subtracted"
}
