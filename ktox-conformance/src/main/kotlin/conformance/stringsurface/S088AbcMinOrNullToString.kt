package conformance.stringsurface.s088abcminornulltostring

// "abc".minOrNull().toString()
fun probe(): String =
    try {
        ("abc".minOrNull().toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
