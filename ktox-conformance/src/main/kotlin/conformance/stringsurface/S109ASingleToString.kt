package conformance.stringsurface.s109asingletostring

// "a".single().toString()
fun probe(): String =
    try {
        ("a".single().toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
