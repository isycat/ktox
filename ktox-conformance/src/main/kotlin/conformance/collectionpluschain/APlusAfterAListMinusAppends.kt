package conformance.collectionpluschain.aplusafteralistminusappends

fun probe(): String = (listOf(1, 2, 1) - 1 + 9).joinToString(",")
