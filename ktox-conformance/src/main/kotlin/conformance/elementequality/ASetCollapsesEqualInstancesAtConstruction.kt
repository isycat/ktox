package conformance.elementequality.asetcollapsesequalinstancesatconstruction

data class P(val a: Int)

fun probe(): String {
    val literal = setOf(P(1), P(1), P(2)).size
    val converted = listOf(P(1), P(1)).toSet().size
    val copied = HashSet(listOf(P(1), P(1))).size
    return "$literal/$converted/$copied"
}
