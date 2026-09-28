package conformance.stringsurface.s096abcdeftakelast

// "abcdef".takeLast(0)
fun probe(): String =
    try {
        ("abcdef".takeLast(0)).toString()
    } catch (e: Exception) {
        "threw"
    }
