package conformance.stringsurface.s023axbxreplacex

// "aXbX".replace("X", "-")
fun probe(): String =
    try {
        ("aXbX".replace("X", "-")).toString()
    } catch (e: Exception) {
        "threw"
    }
