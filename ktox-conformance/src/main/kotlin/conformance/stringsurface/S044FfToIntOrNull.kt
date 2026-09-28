package conformance.stringsurface.s044fftointornull

// "ff".toIntOrNull(16)
fun probe(): String =
    try {
        ("ff".toIntOrNull(16)).toString()
    } catch (e: Exception) {
        "threw"
    }
