package conformance.stringsurface.s125iswhitespace

// ' '.isWhitespace()
fun probe(): String =
    try {
        (' '.isWhitespace()).toString()
    } catch (e: Exception) {
        "threw"
    }
