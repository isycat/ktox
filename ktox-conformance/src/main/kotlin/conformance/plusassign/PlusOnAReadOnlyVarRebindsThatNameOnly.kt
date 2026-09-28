package conformance.plusassign.plusonareadonlyvarrebindsthatnameonly

fun probe(): String {
    var xs: List<Int> = listOf(1)
    val kept = xs
    xs = xs + 2
    return "" + xs.size + "|" + kept.size
}
