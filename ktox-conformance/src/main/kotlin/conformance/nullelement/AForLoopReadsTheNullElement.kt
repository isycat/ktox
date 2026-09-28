package conformance.nullelement.aforloopreadsthenullelement

fun probe(): String {
    val xs = listOf("a", null, "b")
    var nulls = 0
    for (x in xs) {
        if (x == null) nulls += 1
    }
    return "$nulls"
}
