package conformance.stringsurface.s068abcgettostring

// "abc".get(1).toString()
fun probe(): String =
    try {
        ("abc".get(1).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
