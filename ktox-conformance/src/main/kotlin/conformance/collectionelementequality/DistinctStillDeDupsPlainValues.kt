package conformance.collectionelementequality.distinctstilldedupsplainvalues

fun probe(): String = listOf(1, 1, 2, 3, 2).distinct().joinToString(",")
