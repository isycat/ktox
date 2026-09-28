package conformance.sortedwithcomparator.asetsortedwithacomparatoranswersalistinthatorder

fun probe(): String = setOf(5, 1, 4, 2).sortedWith { a, b -> a - b }.joinToString(",")
