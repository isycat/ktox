package conformance.stringsurface.s082aanyitisdigit

// "a1".any { it.isDigit() }
fun probe(): String =
    try {
        ("a1".any { it.isDigit() }).toString()
    } catch (e: Exception) {
        "threw"
    }
