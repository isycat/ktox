package conformance.whenvaluetype.astringwhenjoinsastring

fun probe(): String {
    val n = 2
    val word = when (n) {
        1 -> "one"
        2 -> "two"
        else -> "many"
    }
    return word + "," + when (n) {
        1 -> "first"
        else -> "later"
    }
}
