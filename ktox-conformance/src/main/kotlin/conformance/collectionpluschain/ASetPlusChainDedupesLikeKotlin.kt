package conformance.collectionpluschain.asetpluschaindedupeslikekotlin

fun probe(): String = (setOf(1, 2) + setOf(2, 3) + 3).joinToString(",")
