package conformance.languageshapes8.nullablecollectionsfilternotnullmapnotnullfirstornullandlast

fun probe(): String {
    val xs: List<Int?> = listOf(1, null, 3, null, 5)
    val nn = xs.filterNotNull()
    val mapped = listOf("1", "x", "3").mapNotNull { it.toIntOrNull() }
    val first = xs.firstOrNull { it != null && it > 2 }
    val none: List<Int>? = null
    val safeSize = none?.size ?: -1
    val orEmpty = none.orEmpty().size
    val filled = emptyList<Int>().ifEmpty { listOf(9) }
    val total = xs.sumOf { it ?: 0 }
    val last = xs.lastOrNull { it != null }
    val maybe: String? = listOf("a", "b").getOrNull(5)
    val joined = listOf(null, "x", null).joinToString("") { it ?: "_" }
    val blank = "   ".ifBlank { "blank" }
    val emptyMax = emptyList<Int>().maxOrNull()
    return "" + nn + mapped + first + safeSize + orEmpty + filled + total + last + maybe + joined + blank + emptyMax
}
