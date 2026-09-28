package conformance.collectionpluschain.aplusafterasetminuskeepssetsemantics

fun probe(): String = (setOf(1, 2, 3) - 1 + 9).joinToString(",")
