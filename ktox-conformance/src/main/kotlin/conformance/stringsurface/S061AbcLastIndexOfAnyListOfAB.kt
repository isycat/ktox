package conformance.stringsurface.s061abclastindexofanylistofab

// "abc".lastIndexOfAny(listOf("a", "b"))
fun probe(): String =
    try {
        ("abc".lastIndexOfAny(listOf("a", "b"))).toString()
    } catch (e: Exception) {
        "threw"
    }
