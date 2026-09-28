package conformance.collectionelementequality.subtractingalistremovesitselements

fun probe(): String = (listOf(1, 2, 3) - listOf(1, 3)).joinToString(",")
