package conformance.numericcompareto.acomparatorwrittenasacomparetolambdasorts

fun probe(): String = listOf(5, 1, 4).sortedWith { a, b -> a.compareTo(b) }.joinToString(",")
