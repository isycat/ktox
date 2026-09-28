package conformance.collectionequality.mapscomparebykeyandvalue

fun probe(): String = (mapOf("a" to 1) == mapOf("a" to 1)).toString()
