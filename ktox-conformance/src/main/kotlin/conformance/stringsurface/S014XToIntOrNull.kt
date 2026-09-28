package conformance.stringsurface.s014xtointornull

// "x".toIntOrNull()
fun probe(): String =
    try {
        ("x".toIntOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }
