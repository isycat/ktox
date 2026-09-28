package conformance.collectionelementequality.subtractingasingleelementremovesonlythefirstoccurrence

fun probe(): String = (listOf(1, 2, 1) - 1).joinToString(",")
