package conformance.whensubjectequality.astringsubjectstillmatches

fun probe(): String {
    val s = "ab"
    return when (s) {
        "zz" -> "wrong"
        "ab" -> "hit"
        else -> "miss"
    }
}
