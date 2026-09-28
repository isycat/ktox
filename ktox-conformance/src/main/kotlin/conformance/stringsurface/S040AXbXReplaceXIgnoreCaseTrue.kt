package conformance.stringsurface.s040axbxreplacexignorecasetrue

// "aXbX".replace("x", "-", ignoreCase = true)
fun probe(): String =
    try {
        ("aXbX".replace("x", "-", ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
