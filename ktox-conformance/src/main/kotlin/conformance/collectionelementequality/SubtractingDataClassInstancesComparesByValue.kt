package conformance.collectionelementequality.subtractingdataclassinstancescomparesbyvalue

data class P(val a: Int)

fun probe(): String = (listOf(P(1), P(2)) - listOf(P(1))).joinToString(",") { it.a.toString() }
