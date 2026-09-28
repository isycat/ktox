package conformance.stringsurface.s060abcindexofanylistofcb

// "abc".indexOfAny(listOf("c", "b"))
fun probe(): String =
    try {
        ("abc".indexOfAny(listOf("c", "b"))).toString()
    } catch (e: Exception) {
        "threw"
    }
