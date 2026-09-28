package conformance.elementequality.setplusandminusoperatorscomparebyvalue

data class P(val a: Int)

fun probe(): String {
    val plus = (setOf(P(1)) + P(1)).size
    val minus = (setOf(P(1), P(2)) - P(1)).size
    val listMinus = (listOf(P(1)) - listOf(P(1))).size
    return "$plus/$minus/$listMinus"
}
