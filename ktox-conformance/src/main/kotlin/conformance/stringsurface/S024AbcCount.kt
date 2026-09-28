package conformance.stringsurface.s024abccount

// "abc".count()
fun probe(): String =
    try {
        ("abc".count()).toString()
    } catch (e: Exception) {
        "threw"
    }
