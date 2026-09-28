package conformance.elementequality.setmembershipfindsanequalinstanceinbothspellings

data class P(val a: Int)

fun probe(): String {
    val s = setOf(P(1), P(2))
    return "${s.contains(P(1))}/${P(2) in s}/${P(3) in s}"
}
