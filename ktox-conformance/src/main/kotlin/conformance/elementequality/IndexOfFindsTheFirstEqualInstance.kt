package conformance.elementequality.indexoffindsthefirstequalinstance

data class P(val a: Int)

fun probe(): String = listOf(P(1), P(2), P(1)).indexOf(P(1)).toString()
