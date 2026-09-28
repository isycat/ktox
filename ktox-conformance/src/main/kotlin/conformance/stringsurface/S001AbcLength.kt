package conformance.stringsurface.s001abclength

// "abc".length
fun probe(): String =
    try {
        ("abc".length).toString()
    } catch (e: Exception) {
        "threw"
    }
