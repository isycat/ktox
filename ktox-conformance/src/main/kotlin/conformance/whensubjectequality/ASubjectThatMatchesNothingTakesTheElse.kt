package conformance.whensubjectequality.asubjectthatmatchesnothingtakestheelse

fun probe(): String {
    val xs: List<Int> = listOf(1, 2)
    return when (xs) {
        listOf(3) -> "wrong"
        else -> "miss"
    }
}
