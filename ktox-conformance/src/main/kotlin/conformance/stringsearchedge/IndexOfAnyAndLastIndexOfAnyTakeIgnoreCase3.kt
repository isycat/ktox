package conformance.stringsearchedge.indexofanyandlastindexofanytakeignorecase3

fun probe(): String {
    val mixed = "aXbX"
    val on = true
    val off = false
    return listOf(
        mixed.indexOfAny(listOf("x"), ignoreCase = true),
        mixed.lastIndexOfAny(listOf("x", "b"), ignoreCase = true),
        mixed.indexOfAny(charArrayOf('x'), ignoreCase = true),
        mixed.lastIndexOfAny(charArrayOf('X'), 2, ignoreCase = true),
        mixed.indexOfAny(listOf("x"), ignoreCase = on),
        mixed.indexOfAny(listOf("x"), ignoreCase = off),
    ).joinToString("|")
}
