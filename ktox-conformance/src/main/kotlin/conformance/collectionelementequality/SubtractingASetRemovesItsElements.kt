package conformance.collectionelementequality.subtractingasetremovesitselements

fun probe(): String = (setOf(1, 2, 3) - setOf(1)).joinToString(",")
