package conformance.stringsurface.s112abcgetornulltostring

// "abc".getOrNull(9)?.toString()
fun probe(): String =
    try {
        ("abc".getOrNull(9)?.toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
