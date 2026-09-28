package conformance.collectionedgeops.partitionsplitsbythepredicate

fun probe(): String {
    val (evens, odds) = listOf(1, 2, 3, 4, 5).partition { it % 2 == 0 }
    return evens.joinToString(",") + "|" + odds.joinToString(",")
}
