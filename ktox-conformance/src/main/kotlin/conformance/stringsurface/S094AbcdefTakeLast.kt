package conformance.stringsurface.s094abcdeftakelast

// "abcdef".takeLast(2)
fun probe(): String =
    try {
        ("abcdef".takeLast(2)).toString()
    } catch (e: Exception) {
        "threw"
    }
