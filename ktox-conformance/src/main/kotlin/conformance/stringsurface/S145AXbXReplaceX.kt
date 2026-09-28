package conformance.stringsurface.s145axbxreplacex

// "aXbX".replace('X', '-')
fun probe(): String =
    try {
        ("aXbX".replace('X', '-')).toString()
    } catch (e: Exception) {
        "threw"
    }
