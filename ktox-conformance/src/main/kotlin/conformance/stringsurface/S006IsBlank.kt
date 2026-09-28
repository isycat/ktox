package conformance.stringsurface.s006isblank

// "  ".isBlank()
fun probe(): String =
    try {
        ("  ".isBlank()).toString()
    } catch (e: Exception) {
        "threw"
    }
