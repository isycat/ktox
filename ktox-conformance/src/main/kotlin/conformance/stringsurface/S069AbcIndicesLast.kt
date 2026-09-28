package conformance.stringsurface.s069abcindiceslast

// "abc".indices.last
fun probe(): String =
    try {
        ("abc".indices.last).toString()
    } catch (e: Exception) {
        "threw"
    }
