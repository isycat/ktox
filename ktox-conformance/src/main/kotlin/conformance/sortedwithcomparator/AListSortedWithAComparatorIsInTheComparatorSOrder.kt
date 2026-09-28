package conformance.sortedwithcomparator.alistsortedwithacomparatorisinthecomparatorsorder

fun probe(): String = listOf(5, 1, 4, 2).sortedWith { a, b -> a - b }.joinToString(",")
