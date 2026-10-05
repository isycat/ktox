package conformance.nullelement.anorderingseesthenullthelistholds

// A list's null reaches every ordering as the null it is - a sort's selector and comparator, the extremes found by a
// selector or a comparator - and the element an ordering answers is that null.
fun probe(): String {
    val xs = listOf(2, null, 1)
    val firstNull = listOf(null, 3, 1)
    val nullsSmall = Comparator<Int?> { a, b -> (a ?: Int.MIN_VALUE).compareTo(b ?: Int.MIN_VALUE) }
    val nullsBig = Comparator<Int?> { a, b -> (a ?: Int.MAX_VALUE).compareTo(b ?: Int.MAX_VALUE) }
    val sorted = mutableListOf<Int?>(3, null, 1).apply { sortWith(nullsBig) }
    return listOf(
        xs.sortedBy { it ?: 0 },
        xs.sortedByDescending { it ?: 9 },
        xs.sortedWith(nullsSmall),
        xs.sortedWith(nullsBig.reversed()),
        sorted,
        firstNull.maxOf { it ?: 0 },
        firstNull.minOf { it ?: 0 },
        firstNull.maxOfOrNull { it ?: 5 },
        firstNull.minOfOrNull { it ?: 5 },
        firstNull.maxOfWith(naturalOrder()) { it ?: 4 },
        firstNull.minOfWith(naturalOrder()) { it ?: 4 },
        firstNull.minWith(nullsSmall) == null,
        firstNull.maxWith(nullsSmall),
        xs.maxWithOrNull(nullsBig) == null,
        xs.minWithOrNull(nullsBig),
        firstNull.firstOrNull() == null,
        firstNull.first() == null,
    ).joinToString("|")
}
