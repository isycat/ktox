package conformance.collectionelementequality.distinctdedupsequaldataclassinstances

data class P(val a: Int)

fun probe(): String = listOf(P(1), P(1), P(2)).distinct().size.toString()
