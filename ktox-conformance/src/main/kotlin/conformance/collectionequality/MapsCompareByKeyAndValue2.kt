package conformance.collectionequality.mapscomparebykeyandvalue2

fun probe(): String = (mapOf("a" to 1) == mapOf("a" to 2)).toString()
