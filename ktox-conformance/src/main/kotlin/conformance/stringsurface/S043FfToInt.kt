package conformance.stringsurface.s043fftoint

// "ff".toInt(16)
fun probe(): String =
    try {
        ("ff".toInt(16)).toString()
    } catch (e: Exception) {
        "threw"
    }
