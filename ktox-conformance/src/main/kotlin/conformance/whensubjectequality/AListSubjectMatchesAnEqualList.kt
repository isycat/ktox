package conformance.whensubjectequality.alistsubjectmatchesanequallist

fun probe(): String {
    val xs: List<Int> = listOf(1, 2)
    return when (xs) {
        listOf(3) -> "wrong"
        listOf(1, 2) -> "hit"
        else -> "miss"
    }
}
